package ru.mephi.sentiment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class LlmResponseParserTest {

    private final LlmResponseParser parser = new LlmResponseParser(new ObjectMapper());

    @Test
    void parsesValidJson() {
        assertThat(parser.parse("{\"sentiment\":\"positive\"}")).isEqualTo("positive");
        assertThat(parser.parse("{\"sentiment\":\"negative\"}")).isEqualTo("negative");
        assertThat(parser.parse("{\"sentiment\":\"neutral\"}")).isEqualTo("neutral");
    }

    @Test
    void parsesJsonSurroundedByProse() {
        assertThat(parser.parse("Sure! Here is the answer: {\"sentiment\":\"negative\"} — hope it helps."))
                .isEqualTo("negative");
    }

    @Test
    void parsesJsonInsideMarkdownFence() {
        assertThat(parser.parse("```json\n{\"sentiment\":\"positive\"}\n```")).isEqualTo("positive");
    }

    @Test
    void parsesDoubleEncodedJson() {
        assertThat(parser.parse("\"{\\\"sentiment\\\":\\\"positive\\\"}\"")).isEqualTo("positive");
    }

    @Test
    void acceptsRussianSynonymsAndCase() {
        assertThat(parser.parse("{\"sentiment\":\"POSITIVE\"}")).isEqualTo("positive");
        assertThat(parser.parse("{\"sentiment\":\"Негативный\"}")).isEqualTo("negative");
    }

    @Test
    void rejectsUnknownSentimentValue() {
        assertThatThrownBy(() -> parser.parse("{\"sentiment\":\"banana\"}"))
                .isInstanceOf(LlmResponseParser.InvalidLlmResponseException.class)
                .hasMessageContaining("banana");
    }

    @Test
    void rejectsResponseWithoutJsonObject() {
        assertThatThrownBy(() -> parser.parse("I think this text is positive."))
                .isInstanceOf(LlmResponseParser.InvalidLlmResponseException.class);
    }

    @Test
    void rejectsMalformedJson() {
        assertThatThrownBy(() -> parser.parse("{\"sentiment\": \"positive\""))
                .isInstanceOf(LlmResponseParser.InvalidLlmResponseException.class);
    }

    @Test
    void rejectsMissingSentimentField() {
        assertThatThrownBy(() -> parser.parse("{\"label\":\"positive\"}"))
                .isInstanceOf(LlmResponseParser.InvalidLlmResponseException.class)
                .hasMessageContaining("sentiment");
    }

    @Test
    void rejectsEmptyResponse() {
        assertThatThrownBy(() -> parser.parse("   "))
                .isInstanceOf(LlmResponseParser.InvalidLlmResponseException.class);
    }
}
