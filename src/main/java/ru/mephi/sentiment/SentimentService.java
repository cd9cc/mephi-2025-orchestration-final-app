package ru.mephi.sentiment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import ru.mephi.sentiment.dto.SentimentResponse;

/**
 * Orchestrates sentiment analysis: LLM with retries and cache, dictionary
 * fallback and the local-only engine.
 */
@Service
public class SentimentService {

    private static final Logger log = LoggerFactory.getLogger(SentimentService.class);

    public static final int MAX_TEXT_LENGTH = 2000;
    public static final String ENGINE_LLM = "llm";
    public static final String ENGINE_LOCAL = "local";

    private final OllamaClient ollamaClient;
    private final LlmResponseParser parser;
    private final FallbackLexicon lexicon;
    private final SentimentMetrics metrics;
    private final OllamaProperties properties;

    /** Bounded LRU cache of successful LLM answers, keyed by SHA-256. */
    private final Map<String, CachedAnswer> cache;

    public SentimentService(OllamaClient ollamaClient,
                            LlmResponseParser parser,
                            FallbackLexicon lexicon,
                            SentimentMetrics metrics,
                            OllamaProperties properties) {
        this.ollamaClient = ollamaClient;
        this.parser = parser;
        this.lexicon = lexicon;
        this.metrics = metrics;
        this.properties = properties;
        int maxSize = Math.max(1, properties.cacheSize());
        this.cache = Collections.synchronizedMap(new LinkedHashMap<>(1024, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CachedAnswer> eldest) {
                return size() > maxSize;
            }
        });
    }

    /**
     * Analyses the text.
     *
     * @param rawText text to analyse (already validated by the controller)
     * @param engine  {@code llm} (default) or {@code local}
     */
    public SentimentResponse analyze(String rawText, String engine) {        long start = System.nanoTime();
        String text = rawText.trim();
        String normalizedEngine = normalizeEngine(engine);

        FallbackLexicon.Result lexical = lexicon.analyze(text);

        SentimentResponse response;
        if (ENGINE_LOCAL.equals(normalizedEngine)) {
            response = new SentimentResponse(text, lexical.sentiment(), lexical.confidence(),
                    "local-lexicon", "local", 0);
        } else {
            response = analyzeWithLlm(text, lexical);
        }

        long latencyMs = Math.max(0, Duration.ofNanos(System.nanoTime() - start).toMillis());
        metrics.recordRequest(response.sentiment());
        SentimentResponse timed = new SentimentResponse(response.text(), response.sentiment(),
                response.confidence(), response.model(), response.source(), latencyMs);
        log.debug("text length={} engine={} -> {} ({}, {} ms)", text.length(), normalizedEngine,
                timed.sentiment(), timed.source(), latencyMs);
        return timed;
    }

    private SentimentResponse analyzeWithLlm(String text, FallbackLexicon.Result lexical) {
        String cacheKey = sha256(properties.model() + "\n" + text);
        CachedAnswer cached = cache.get(cacheKey);
        if (cached != null) {
            metrics.recordCacheHit();
            return new SentimentResponse(text, cached.sentiment(), cached.confidence(),
                    properties.model(), "llm", 0);
        }
        metrics.recordCacheMiss();

        try {
            String raw = ollamaClient.generate(text);
            String sentiment = parser.parse(raw);
            metrics.recordLlmCall("ok");

            double confidence = confidenceFor(sentiment, lexical.sentiment());
            CachedAnswer answer = new CachedAnswer(sentiment, confidence);
            cache.put(cacheKey, answer);
            metrics.setCacheSize(cache.size());

            return new SentimentResponse(text, sentiment, confidence,
                    properties.model(), "llm", 0);
        } catch (LlmResponseParser.InvalidLlmResponseException e) {
            metrics.recordLlmCall("invalid");
            log.warn("LLM returned an invalid answer, using fallback: {}", e.getMessage());
            return fallback(text, lexical);
        } catch (OllamaClient.OllamaException e) {
            metrics.recordLlmCall(e.kind() == OllamaClient.OllamaException.Kind.TIMEOUT ? "timeout" : "error");
            log.warn("Ollama call failed ({}), using fallback: {}", e.kind(), e.getMessage());
            return fallback(text, lexical);
        }
    }

    private SentimentResponse fallback(String text, FallbackLexicon.Result lexical) {
        metrics.recordFallback();
        return new SentimentResponse(text, lexical.sentiment(), lexical.confidence(),
                "fallback-lexicon", "fallback", 0);
    }

    /** Returns the current counters for {@code GET /api/stats}. */
    public SentimentMetrics.Stats stats() {
        return metrics.stats();
    }

    private static String normalizeEngine(String engine) {
        if (engine == null || engine.isBlank()) {
            return ENGINE_LLM;
        }
        String normalized = engine.trim().toLowerCase(java.util.Locale.ROOT);
        if (!ENGINE_LLM.equals(normalized) && !ENGINE_LOCAL.equals(normalized)) {
            throw new InvalidRequestException("engine must be 'llm' or 'local'");
        }
        return normalized;
    }

    private static double confidenceFor(String llmSentiment, String lexicalSentiment) {
        if (llmSentiment.equals(lexicalSentiment)) {
            return 0.9;
        }
        if ("neutral".equals(llmSentiment) || "neutral".equals(lexicalSentiment)) {
            return 0.75;
        }
        return 0.65;
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * Validation error mapped to HTTP 400.
     */
    public static class InvalidRequestException extends RuntimeException {
        public InvalidRequestException(String message) {
            super(message);
        }
    }

    private record CachedAnswer(String sentiment, double confidence) {
    }
}
