package ru.mephi.sentiment.dto;

import java.time.Instant;

/**
 * JSON body returned for validation errors.
 */
public record ErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path) {
}
