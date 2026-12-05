package ru.mephi.sentiment;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Minimal client for the Ollama {@code /api/generate} endpoint.
 *
 * <p>The client asks the model for a JSON answer with zero temperature, uses a
 * 3 s connect timeout and 20 s read timeout and retries once on transport
 * errors or timeouts. Every call is measured with the
 * {@code sentiment_llm_latency_seconds} timer.</p>
 */
@Component
public class OllamaClient {

    private static final Logger log = LoggerFactory.getLogger(OllamaClient.class);

    private static final String PROMPT_TEMPLATE = """
            Ты — классификатор тональности текста. Отвечай ТОЛЬКО JSON-объектом
            {"sentiment":"positive|negative|neutral"} без пояснений.
            You are a sentiment classifier. Reply ONLY with a JSON object
            {"sentiment":"positive|negative|neutral"} and nothing else.
            Правило: если текст только сообщает факт и не содержит оценки, ответ — neutral.
            Rule: if the text only states a fact and contains no opinion, answer neutral.
            Явные оценочные слова (отлично, ужасно, amazing, terrible) важнее этого правила.

            Пример 1 / Example 1:
            Текст: "Отличный сервис, доставили быстро и всё работает."
            Ответ: {"sentiment":"positive"}

            Пример 2 / Example 2:
            Text: "Terrible quality, the item broke after two days."
            Ответ: {"sentiment":"negative"}

            Пример 3 / Example 3:
            Text: "The package arrived on Tuesday."
            Ответ: {"sentiment":"neutral"}

            Текст для анализа / Text to analyze:
            "%s"

            Ответ / Answer:
            """;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final OllamaProperties properties;
    private final SentimentMetrics metrics;

    public OllamaClient(ObjectMapper objectMapper, OllamaProperties properties, SentimentMetrics metrics) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.metrics = metrics;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    /**
     * Sends the text to Ollama and returns the raw {@code response} field.
     *
     * @throws OllamaException when all attempts fail
     */
    public String generate(String text) {
        long start = System.nanoTime();
        OllamaException.Kind lastKind = OllamaException.Kind.ERROR;
        String lastMessage = "unknown error";

        int attempts = Math.max(1, properties.maxRetries() + 1);
        try {
            for (int attempt = 1; attempt <= attempts; attempt++) {
                try {
                    String body = requestBody(text);
                    HttpRequest request = HttpRequest.newBuilder()
                            .uri(URI.create(properties.baseUrl() + "/api/generate"))
                            .timeout(Duration.ofSeconds(properties.readTimeoutSeconds()))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build();

                    HttpResponse<String> response = httpClient.send(request,
                            HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() != 200) {
                        lastKind = OllamaException.Kind.ERROR;
                        lastMessage = "HTTP " + response.statusCode() + ": " + abbreviate(response.body());
                        log.warn("Ollama attempt {}/{} failed: {}", attempt, attempts, lastMessage);
                        continue;
                    }

                    JsonNode root = objectMapper.readTree(response.body());
                    String content = root.path("response").asText("");
                    if (content.isBlank()) {
                        lastKind = OllamaException.Kind.ERROR;
                        lastMessage = "empty response field: " + abbreviate(response.body());
                        log.warn("Ollama attempt {}/{} failed: {}", attempt, attempts, lastMessage);
                        continue;
                    }
                    return content;
                } catch (HttpTimeoutException e) {
                    lastKind = OllamaException.Kind.TIMEOUT;
                    lastMessage = "timeout after " + properties.readTimeoutSeconds() + "s";
                    log.warn("Ollama attempt {}/{} timed out", attempt, attempts);
                } catch (IOException e) {
                    lastKind = OllamaException.Kind.ERROR;
                    lastMessage = e.getClass().getSimpleName() + ": " + e.getMessage();
                    log.warn("Ollama attempt {}/{} failed: {}", attempt, attempts, lastMessage);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new OllamaException(OllamaException.Kind.ERROR,
                            "interrupted while calling Ollama", e);
                }
            }
        } finally {
            metrics.recordLlmLatency(Duration.ofNanos(System.nanoTime() - start));
        }

        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        log.warn("Ollama call failed after {} attempt(s) in {} ms: {}", attempts, elapsed.toMillis(), lastMessage);
        throw new OllamaException(lastKind, lastMessage);
    }

    /** Returns the configured model name. */
    public String model() {
        return properties.model();
    }

    private String requestBody(String text) throws IOException {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", 0);
        options.put("num_predict", 24);
        // Fixed seed makes the tiny 0.5B model reproducible at temperature 0.
        options.put("seed", 42);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.model());
        payload.put("prompt", PROMPT_TEMPLATE.formatted(text.replace("\"", "'")));
        payload.put("stream", false);
        payload.put("format", "json");
        payload.put("options", options);
        return objectMapper.writeValueAsString(payload);
    }

    private static String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String oneLine = value.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= 200 ? oneLine : oneLine.substring(0, 200) + "...";
    }

    /**
     * Failure of an Ollama call.
     */
    public static class OllamaException extends RuntimeException {

        public enum Kind {
            ERROR,
            TIMEOUT
        }

        private final Kind kind;

        public OllamaException(Kind kind, String message) {
            super(message);
            this.kind = kind;
        }

        public OllamaException(Kind kind, String message, Throwable cause) {
            super(message, cause);
            this.kind = kind;
        }

        public Kind kind() {
            return kind;
        }
    }
}
