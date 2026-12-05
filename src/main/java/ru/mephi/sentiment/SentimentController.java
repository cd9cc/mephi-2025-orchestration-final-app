package ru.mephi.sentiment;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import ru.mephi.sentiment.dto.SentimentRequest;
import ru.mephi.sentiment.dto.SentimentResponse;

/**
 * REST API of the sentiment service.
 */
@RestController
public class SentimentController {

    private final SentimentService sentimentService;

    public SentimentController(SentimentService sentimentService) {
        this.sentimentService = sentimentService;
    }

    @GetMapping("/api/sentiment")
    public SentimentResponse analyzeGet(
            @RequestParam(required = false) String text,
            @RequestParam(required = false) String engine) {
        validateText(text);
        return sentimentService.analyze(text, engine);
    }

    @PostMapping("/api/sentiment")
    public SentimentResponse analyzePost(@RequestBody(required = false) SentimentRequest request) {
        if (request == null) {
            throw new SentimentService.InvalidRequestException("request body with 'text' is required");
        }
        validateText(request.text());
        return sentimentService.analyze(request.text(), request.engine());
    }

    @GetMapping("/api/stats")
    public SentimentMetrics.Stats stats() {
        return sentimentService.stats();
    }

    @GetMapping("/api/health")
    public String health() {
        return "ok";
    }

    private static void validateText(String text) {
        if (text == null || text.isBlank()) {
            throw new SentimentService.InvalidRequestException("text must not be empty");
        }
        if (text.length() > SentimentService.MAX_TEXT_LENGTH) {
            throw new SentimentService.InvalidRequestException(
                    "text must be at most " + SentimentService.MAX_TEXT_LENGTH + " characters");
        }
    }
}
