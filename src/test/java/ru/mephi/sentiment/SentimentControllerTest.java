package ru.mephi.sentiment;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import ru.mephi.sentiment.dto.SentimentResponse;

@WebMvcTest(SentimentController.class)
class SentimentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SentimentService sentimentService;

    @Test
    void getReturnsAnalysis() throws Exception {
        when(sentimentService.analyze("Отличный сервис", null))
                .thenReturn(new SentimentResponse("Отличный сервис", "positive", 0.9,
                        "qwen2.5:0.5b", "llm", 412));

        mockMvc.perform(get("/api/sentiment").param("text", "Отличный сервис"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Отличный сервис"))
                .andExpect(jsonPath("$.sentiment").value("positive"))
                .andExpect(jsonPath("$.confidence").value(0.9))
                .andExpect(jsonPath("$.model").value("qwen2.5:0.5b"))
                .andExpect(jsonPath("$.source").value("llm"))
                .andExpect(jsonPath("$.latency_ms").value(412));
    }

    @Test
    void getSupportsLocalEngine() throws Exception {
        when(sentimentService.analyze("Ужасный сервис", "local"))
                .thenReturn(new SentimentResponse("Ужасный сервис", "negative", 0.75,
                        "local-lexicon", "local", 3));

        mockMvc.perform(get("/api/sentiment")
                        .param("text", "Ужасный сервис")
                        .param("engine", "local"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("local"))
                .andExpect(jsonPath("$.sentiment").value("negative"));
    }

    @Test
    void postReturnsAnalysis() throws Exception {
        when(sentimentService.analyze("The package arrived on Tuesday.", "llm"))
                .thenReturn(new SentimentResponse("The package arrived on Tuesday.", "neutral", 0.75,
                        "qwen2.5:0.5b", "llm", 250));

        mockMvc.perform(post("/api/sentiment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"The package arrived on Tuesday.\",\"engine\":\"llm\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sentiment").value("neutral"))
                .andExpect(jsonPath("$.source").value("llm"));
    }

    @Test
    void emptyTextReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/sentiment").param("text", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("text must not be empty"));
    }

    @Test
    void missingTextReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/sentiment"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("text must not be empty"));
    }

    @Test
    void tooLongTextReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/sentiment").param("text", "a".repeat(2001)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("text must be at most 2000 characters"));
    }

    @Test
    void emptyPostBodyReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/sentiment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("text must not be empty"));
    }

    @Test
    void malformedJsonReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/sentiment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void statsAreProxied() throws Exception {
        when(sentimentService.stats()).thenReturn(new SentimentMetrics.Stats(
                3,
                java.util.Map.of("positive", 1L, "negative", 1L, "neutral", 1L),
                new SentimentMetrics.Llm(2, 0, 0, 0),
                new SentimentMetrics.Cache(1, 2, 1),
                0));

        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.bySentiment.positive").value(1))
                .andExpect(jsonPath("$.llm.ok").value(2))
                .andExpect(jsonPath("$.cache.hits").value(1));
    }
}
