package ru.mephi.sentiment;

import java.time.Instant;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import ru.mephi.sentiment.dto.ErrorResponse;

/**
 * Maps validation and malformed-body errors to a small JSON payload.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(SentimentService.InvalidRequestException.class)
    public ResponseEntity<ErrorResponse> handleInvalidRequest(SentimentService.InvalidRequestException e,
                                                              HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, e.getMessage(), request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException e,
                                                              HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "request body must be valid JSON", request);
    }

    private static ResponseEntity<ErrorResponse> error(HttpStatus status, String message,
                                                       HttpServletRequest request) {
        return ResponseEntity.status(status).body(new ErrorResponse(
                Instant.now(), status.value(), status.getReasonPhrase(), message, request.getRequestURI()));
    }
}
