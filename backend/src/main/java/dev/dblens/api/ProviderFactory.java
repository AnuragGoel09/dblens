package dev.dblens.api;

import dev.dblens.config.AiProperties;
import dev.dblens.explain.llm.EndpointPolicy;
import dev.dblens.explain.llm.LlmException;
import dev.dblens.explain.llm.LlmProvider;
import dev.dblens.explain.llm.OpenAiCompatibleProvider;
import dev.dblens.explain.llm.ProviderPreset;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Creates a provider for one request, from the user's own settings or the operator's demo settings.
 * Providers are not cached: a user's key lives only for the duration of their request.
 */
@Component
public class ProviderFactory {

    private final AiProperties properties;
    private final EndpointPolicy policy;
    private final HttpClient http;

    public ProviderFactory(AiProperties properties, EndpointPolicy policy, HttpClient llmHttpClient) {
        this.properties = properties;
        this.policy = policy;
        this.http = llmHttpClient;
    }

    /** A provider configured by the user (bring your own key). */
    public LlmProvider forUser(ProviderSettings settings) {
        ProviderPreset preset = preset(settings.preset());
        if (preset.requiresKey() && (settings.apiKey() == null || settings.apiKey().isBlank())) {
            throw new LlmException(LlmException.Kind.CONFIGURATION, "Enter your " + preset.displayName() + " API key.");
        }
        URI base = policy.resolve(preset, settings.baseUrl());
        return new OpenAiCompatibleProvider(preset.displayName(), base, settings.apiKey(), http, properties.requestTimeout());
    }

    /** The operator's demo provider. Call only when the demo is configured. */
    public LlmProvider forDemo() {
        AiProperties.Demo demo = properties.demo();
        ProviderPreset preset = preset(demo.provider());
        // The operator chose this endpoint in server configuration, so the user-facing policy doesn't apply.
        URI base = demo.baseUrl() != null && !demo.baseUrl().isBlank() ? URI.create(demo.baseUrl()) : preset.baseUrl();
        return new OpenAiCompatibleProvider(preset.displayName() + " (DBLens demo)", base, demo.apiKey(), http,
                properties.requestTimeout());
    }

    static ProviderPreset preset(String name) {
        if (name == null || name.isBlank()) {
            throw new LlmException(LlmException.Kind.CONFIGURATION, "Choose an AI provider.");
        }
        try {
            return ProviderPreset.valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new LlmException(LlmException.Kind.CONFIGURATION, "Unknown AI provider: " + name);
        }
    }

    /**
     * A user's provider choice. The key is used for this request only and never stored or logged.
     */
    public record ProviderSettings(String preset, String baseUrl, String model, String apiKey) {

        @Override
        public String toString() {
            return "ProviderSettings[preset=" + preset + ", model=" + model + ", apiKey=" + (apiKey == null ? "none" : "***") + "]";
        }
    }
}
