package ru.mephi.sentiment.dto;

/**
 * Request body for {@code POST /api/sentiment}.
 *
 * @param text   text to analyse
 * @param engine {@code llm} (default) or {@code local}
 */
public record SentimentRequest(String text, String engine) {
}
