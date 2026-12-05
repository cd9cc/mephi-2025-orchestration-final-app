package ru.mephi.sentiment.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Result of sentiment analysis.
 *
 * @param text      original text (trimmed)
 * @param sentiment one of {@code positive}, {@code negative}, {@code neutral}
 * @param confidence confidence in the range 0..1
 * @param model     model that produced the answer ({@code qwen2.5:0.5b},
 *                  {@code fallback-lexicon} or {@code local-lexicon})
 * @param source    where the answer came from: {@code llm}, {@code fallback} or {@code local}
 * @param latencyMs end-to-end processing time in milliseconds
 */
public record SentimentResponse(
        String text,
        String sentiment,
        double confidence,
        String model,
        String source,
        @JsonProperty("latency_ms") long latencyMs) {
}
