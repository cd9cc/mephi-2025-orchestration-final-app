package ru.mephi.sentiment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of the Ollama backend, overridable with environment variables
 * (see {@code application.yml}).
 *
 * @param url               base URL of the Ollama server
 * @param model             model name, for example {@code qwen2.5:0.5b}
 * @param connectTimeoutMs  TCP connect timeout in milliseconds
 * @param readTimeoutSeconds response (read) timeout in seconds
 * @param maxRetries        number of retries after the first failed attempt
 * @param cacheSize         maximum number of cached LLM responses
 */
@ConfigurationProperties(prefix = "app.ollama")
public record OllamaProperties(
        @DefaultValue("http://localhost:11434") String url,
        @DefaultValue("qwen2.5:0.5b") String model,
        @DefaultValue("3000") int connectTimeoutMs,
        @DefaultValue("20") int readTimeoutSeconds,
        @DefaultValue("1") int maxRetries,
        @DefaultValue("1000") int cacheSize) {

    public String baseUrl() {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
