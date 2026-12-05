package ru.mephi.sentiment;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Central place for application metrics and the counters exposed by
 * {@code GET /api/stats}.
 */
@Component
public class SentimentMetrics {

    private static final String[] SENTIMENTS = {"positive", "negative", "neutral"};

    private final MeterRegistry registry;
    private final Map<String, Counter> requestCounters = new ConcurrentHashMap<>();
    private final Map<String, Counter> llmCounters = new ConcurrentHashMap<>();
    private final Timer llmLatency;
    private final Counter fallback;
    private final Counter cacheHits;
    private final Counter cacheMisses;
    private final AtomicLong cacheSize = new AtomicLong();

    private final LongAdder totalRequests = new LongAdder();
    private final Map<String, LongAdder> bySentiment = new ConcurrentHashMap<>();
    private final LongAdder llmOk = new LongAdder();
    private final LongAdder llmError = new LongAdder();
    private final LongAdder llmTimeout = new LongAdder();
    private final LongAdder llmInvalid = new LongAdder();
    private final LongAdder fallbackTotal = new LongAdder();
    private final LongAdder hits = new LongAdder();
    private final LongAdder misses = new LongAdder();

    public SentimentMetrics(MeterRegistry registry) {
        this.registry = registry;
        for (String sentiment : SENTIMENTS) {
            requestCounters.put(sentiment, Counter.builder("sentiment.requests")
                    .description("Analyzed texts by resulting sentiment")
                    .tag("result", sentiment)
                    .register(registry));
            bySentiment.put(sentiment, new LongAdder());
        }
        for (String outcome : new String[]{"ok", "error", "timeout", "invalid"}) {
            llmCounters.put(outcome, Counter.builder("sentiment.llm.calls")
                    .description("Calls to the Ollama backend by outcome")
                    .tag("outcome", outcome)
                    .register(registry));
        }
        this.llmLatency = Timer.builder("sentiment.llm.latency")
                .description("Time spent waiting for the Ollama backend")
                .register(registry);
        this.fallback = Counter.builder("sentiment.fallback")
                .description("Responses produced by the dictionary fallback")
                .register(registry);
        this.cacheHits = Counter.builder("sentiment.cache.hits")
                .description("LLM response cache hits")
                .register(registry);
        this.cacheMisses = Counter.builder("sentiment.cache.misses")
                .description("LLM response cache misses")
                .register(registry);
        Gauge.builder("sentiment.cache.size", cacheSize, AtomicLong::get)
                .description("Number of cached LLM responses")
                .register(registry);
    }

    public void recordRequest(String sentiment) {
        totalRequests.increment();
        Counter counter = requestCounters.get(sentiment);
        if (counter != null) {
            counter.increment();
            bySentiment.get(sentiment).increment();
        }
    }

    public void recordLlmCall(String outcome) {
        Counter counter = llmCounters.get(outcome);
        if (counter != null) {
            counter.increment();
        }
        switch (outcome) {
            case "ok" -> llmOk.increment();
            case "timeout" -> llmTimeout.increment();
            case "invalid" -> llmInvalid.increment();
            default -> llmError.increment();
        }
    }

    public void recordLlmLatency(Duration duration) {
        llmLatency.record(duration);
    }

    public void recordFallback() {
        fallback.increment();
        fallbackTotal.increment();
    }

    public void recordCacheHit() {
        cacheHits.increment();
        hits.increment();
    }

    public void recordCacheMiss() {
        cacheMisses.increment();
        misses.increment();
    }

    public void setCacheSize(long size) {
        cacheSize.set(size);
    }

    public long getCacheSize() {
        return cacheSize.get();
    }

    /** Immutable snapshot for {@code GET /api/stats}. */
    public Stats stats() {
        Map<String, Long> sentiments = new LinkedHashMap<>();
        for (String sentiment : SENTIMENTS) {
            sentiments.put(sentiment, bySentiment.get(sentiment).sum());
        }
        return new Stats(
                totalRequests.sum(),
                sentiments,
                new Llm(llmOk.sum(), llmError.sum(), llmTimeout.sum(), llmInvalid.sum()),
                new Cache(hits.sum(), misses.sum(), cacheSize.get()),
                fallbackTotal.sum());
    }

    /**
     * Counters returned by the stats endpoint.
     */
    public record Stats(
            long total,
            Map<String, Long> bySentiment,
            Llm llm,
            Cache cache,
            long fallback) {
    }

    public record Llm(long ok, long error, long timeout, long invalid) {
    }

    public record Cache(long hits, long misses, long size) {
    }
}
