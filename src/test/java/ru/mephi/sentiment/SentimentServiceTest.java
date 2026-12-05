package ru.mephi.sentiment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ru.mephi.sentiment.dto.SentimentResponse;

@ExtendWith(MockitoExtension.class)
class SentimentServiceTest {

    @Mock
    private OllamaClient ollamaClient;

    private SentimentMetrics metrics;
    private SentimentService service;

    @BeforeEach
    void setUp() {
        metrics = new SentimentMetrics(new SimpleMeterRegistry());
        OllamaProperties properties = new OllamaProperties(
                "http://localhost:11434", "qwen2.5:0.5b", 3000, 20, 1, 10);
        service = new SentimentService(ollamaClient, new LlmResponseParser(new ObjectMapper()),
                new FallbackLexicon(), metrics, properties);
    }

    @Test
    void llmAnswerIsUsedAndCached() {
        String text = "Отличный сервис, всё быстро!";
        when(ollamaClient.generate(text)).thenReturn("{\"sentiment\":\"positive\"}");

        SentimentResponse first = service.analyze(text, null);
        SentimentResponse second = service.analyze(text, "llm");

        assertThat(first.source()).isEqualTo("llm");
        assertThat(first.model()).isEqualTo("qwen2.5:0.5b");
        assertThat(first.sentiment()).isEqualTo("positive");
        assertThat(second.source()).isEqualTo("llm");
        verify(ollamaClient, times(1)).generate(text);
        assertThat(metrics.stats().cache().hits()).isEqualTo(1);
        assertThat(metrics.stats().cache().misses()).isEqualTo(1);
        assertThat(metrics.stats().cache().size()).isEqualTo(1);
    }

    @Test
    void transportErrorTriggersFallback() {
        when(ollamaClient.generate(anyString())).thenThrow(
                new OllamaClient.OllamaException(OllamaClient.OllamaException.Kind.ERROR, "connection refused"));

        SentimentResponse response = service.analyze("Ужасное качество, всё сломалось", "llm");

        assertThat(response.source()).isEqualTo("fallback");
        assertThat(response.sentiment()).isEqualTo("negative");
        assertThat(response.model()).isEqualTo("fallback-lexicon");
        assertThat(metrics.stats().llm().error()).isEqualTo(1);
        assertThat(metrics.stats().fallback()).isEqualTo(1);
    }

    @Test
    void timeoutTriggersFallback() {
        when(ollamaClient.generate(anyString())).thenThrow(
                new OllamaClient.OllamaException(OllamaClient.OllamaException.Kind.TIMEOUT, "read timeout"));

        SentimentResponse response = service.analyze("A wonderful and excellent service", "llm");

        assertThat(response.source()).isEqualTo("fallback");
        assertThat(response.sentiment()).isEqualTo("positive");
        assertThat(metrics.stats().llm().timeout()).isEqualTo(1);
    }

    @Test
    void invalidLlmAnswerTriggersFallback() {
        when(ollamaClient.generate(anyString())).thenReturn("{\"sentiment\":\"banana\"}");

        SentimentResponse response = service.analyze("The package arrived on Tuesday.", "llm");

        assertThat(response.source()).isEqualTo("fallback");
        assertThat(response.sentiment()).isEqualTo("neutral");
        assertThat(metrics.stats().llm().invalid()).isEqualTo(1);
        assertThat(metrics.stats().fallback()).isEqualTo(1);
    }

    @Test
    void localEngineUsesLexiconOnly() {
        SentimentResponse response = service.analyze("Excellent and wonderful service", "local");

        assertThat(response.source()).isEqualTo("local");
        assertThat(response.model()).isEqualTo("local-lexicon");
        assertThat(response.sentiment()).isEqualTo("positive");
        verifyNoInteractions(ollamaClient);
    }

    @Test
    void unknownEngineIsRejected() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.analyze("hello", "gpt"))
                .isInstanceOf(SentimentService.InvalidRequestException.class);
    }
}
