package dev.dblens.explain.llm;

import java.net.URI;
import java.util.Locale;

/**
 * Decides which endpoints the server may call on a user's behalf. Letting users point the server at
 * arbitrary URLs would allow server-side request forgery (reaching internal services), so by default
 * only the public cloud presets at their official URLs are allowed. Operators who self-host can allow
 * Ollama and custom endpoints explicitly.
 */
public final class EndpointPolicy {

    private final boolean allowCustomEndpoints;

    public EndpointPolicy(boolean allowCustomEndpoints) {
        this.allowCustomEndpoints = allowCustomEndpoints;
    }

    public boolean allowsCustomEndpoints() {
        return allowCustomEndpoints;
    }

    /** The base URL to use for a preset and optional override, or an exception explaining why not. */
    public URI resolve(ProviderPreset preset, String baseUrlOverride) {
        if (preset == null) {
            throw new LlmException(LlmException.Kind.CONFIGURATION, "Choose an AI provider.");
        }
        boolean overridden = baseUrlOverride != null && !baseUrlOverride.isBlank();
        if (preset.isPublicCloud() && !overridden) {
            return preset.baseUrl();
        }
        if (!allowCustomEndpoints) {
            throw new LlmException(LlmException.Kind.CONFIGURATION, preset.isPublicCloud()
                    ? "This server only calls " + preset.displayName() + " at its official address."
                    : "This server doesn't call " + preset.displayName() + " endpoints. Use Groq, OpenAI or Gemini, "
                            + "or connect your browser to your local Ollama from the Settings page.");
        }
        URI uri = overridden ? parse(baseUrlOverride) : preset.baseUrl();
        if (uri == null) {
            throw new LlmException(LlmException.Kind.CONFIGURATION, "Enter the endpoint's base URL.");
        }
        return uri;
    }

    private static URI parse(String text) {
        try {
            URI uri = URI.create(text.strip().replaceAll("/+$", ""));
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https") || uri.getHost() == null) {
                throw new IllegalArgumentException();
            }
            if (uri.getUserInfo() != null) {
                throw new LlmException(LlmException.Kind.CONFIGURATION, "Don't put credentials in the endpoint URL.");
            }
            return uri;
        } catch (IllegalArgumentException e) {
            throw new LlmException(LlmException.Kind.CONFIGURATION, "The endpoint must be an http(s) URL.");
        }
    }
}
