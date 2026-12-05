package ru.mephi.sentiment;

import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

/**
 * Parses and validates the raw answer of the LLM.
 *
 * <p>Small models sometimes wrap JSON in prose, markdown fences or even
 * double-encode it as a string. The parser locates the outermost JSON object,
 * extracts the {@code sentiment} field and accepts only the three known classes
 * (plus a short list of obvious synonyms). Everything else is rejected so the
 * service can switch to the dictionary fallback.</p>
 */
@Component
public class LlmResponseParser {

    private static final Map<String, String> SYNONYMS = Map.ofEntries(
            Map.entry("positive", "positive"),
            Map.entry("pos", "positive"),
            Map.entry("положительный", "positive"),
            Map.entry("положительная", "positive"),
            Map.entry("положительно", "positive"),
            Map.entry("позитивный", "positive"),
            Map.entry("позитив", "positive"),
            Map.entry("negative", "negative"),
            Map.entry("neg", "negative"),
            Map.entry("отрицательный", "negative"),
            Map.entry("отрицательная", "negative"),
            Map.entry("отрицательно", "negative"),
            Map.entry("негативный", "negative"),
            Map.entry("негатив", "negative"),
            Map.entry("neutral", "neutral"),
            Map.entry("neu", "neutral"),
            Map.entry("нейтральный", "neutral"),
            Map.entry("нейтральная", "neutral"),
            Map.entry("нейтрально", "neutral"));

    private final ObjectMapper objectMapper;

    public LlmResponseParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Extracts a canonical sentiment from the model output.
     *
     * @param raw raw model response (may contain surrounding prose)
     * @return {@code positive}, {@code negative} or {@code neutral}
     * @throws InvalidLlmResponseException when no valid JSON object/value is found
     */
    public String parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidLlmResponseException("empty LLM response");
        }

        JsonNode root = tryParse(raw.trim());
        if (root == null) {
            int start = raw.indexOf('{');
            int end = raw.lastIndexOf('}');
            if (start < 0 || end <= start) {
                throw new InvalidLlmResponseException("no JSON object in LLM response: " + abbreviate(raw));
            }
            root = tryParse(raw.substring(start, end + 1));
            if (root == null) {
                throw new InvalidLlmResponseException("malformed JSON in LLM response: " + abbreviate(raw));
            }
        }

        // Unwrap double-encoded JSON: "{\"sentiment\":\"positive\"}"
        while (root.isTextual()) {
            JsonNode nested = tryParse(root.asText());
            if (nested == null) {
                throw new InvalidLlmResponseException("double-encoded JSON is malformed: " + abbreviate(raw));
            }
            root = nested;
        }

        JsonNode sentimentNode = root.get("sentiment");
        if (sentimentNode == null) {
            throw new InvalidLlmResponseException("no 'sentiment' field in LLM response: " + abbreviate(raw));
        }

        String value = sentimentNode.asText("").trim().toLowerCase(Locale.ROOT);
        String canonical = SYNONYMS.get(value);
        if (canonical == null) {
            throw new InvalidLlmResponseException("unsupported sentiment value: '" + value + "'");
        }
        return canonical;
    }

    private JsonNode tryParse(String candidate) {
        try {
            return objectMapper.readTree(candidate);
        } catch (Exception e) {
            return null;
        }
    }

    private static String abbreviate(String value) {
        String oneLine = value.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= 120 ? oneLine : oneLine.substring(0, 120) + "...";
    }

    /**
     * Thrown when the model answer cannot be mapped to one of the three classes.
     */
    public static class InvalidLlmResponseException extends RuntimeException {
        public InvalidLlmResponseException(String message) {
            super(message);
        }

        public InvalidLlmResponseException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
