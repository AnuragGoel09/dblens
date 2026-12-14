package dev.dblens.explain.llm;

import java.net.URI;

/**
 * Known providers, all reached through their OpenAI-compatible chat-completions API. Model ids are
 * deliberately not hard-coded: providers retire models often, so the model comes from configuration
 * or from the provider's live model list.
 */
public enum ProviderPreset {
    GROQ("Groq", "https://api.groq.com/openai/v1", true),
    OPENAI("OpenAI", "https://api.openai.com/v1", true),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", true),
    /** Ollama on the server's network (self-hosting). Browsers talk to a user's local Ollama directly. */
    OLLAMA("Ollama", "http://localhost:11434/v1", false),
    /** Any other OpenAI-compatible endpoint, only if the operator allows custom endpoints. */
    CUSTOM("Custom", null, false);

    private final String displayName;
    private final String baseUrl;
    private final boolean requiresKey;

    ProviderPreset(String displayName, String baseUrl, boolean requiresKey) {
        this.displayName = displayName;
        this.baseUrl = baseUrl;
        this.requiresKey = requiresKey;
    }

    public String displayName() {
        return displayName;
    }

    /** Default base URL, or null for CUSTOM. */
    public URI baseUrl() {
        return baseUrl == null ? null : URI.create(baseUrl);
    }

    public boolean requiresKey() {
        return requiresKey;
    }

    /** True for the hosted public APIs, which are always safe for the server to call. */
    public boolean isPublicCloud() {
        return this == GROQ || this == OPENAI || this == GEMINI;
    }
}
