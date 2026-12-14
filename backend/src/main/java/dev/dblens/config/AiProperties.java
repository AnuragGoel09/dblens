package dev.dblens.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Optional AI settings under {@code dblens.ai}. With nothing configured, DBLens works fully and users
 * can still bring their own key.
 *
 * @param requestTimeout        how long to wait for a provider
 * @param allowCustomEndpoints  let the server call Ollama or custom URLs (self-hosting only: on a public
 *                              server this would allow server-side request forgery)
 * @param demo                  free demo on the operator's key
 */
@Validated
@ConfigurationProperties(prefix = "dblens.ai")
public record AiProperties(Duration requestTimeout, boolean allowCustomEndpoints, Demo demo) {

    public AiProperties {
        requestTimeout = requestTimeout == null ? Duration.ofSeconds(60) : requestTimeout;
        demo = demo == null ? new Demo(null, null, null, null, 5, 300, false, null) : demo;
    }

    /**
     * @param provider          GROQ, OPENAI, GEMINI (or OLLAMA/CUSTOM with custom endpoints allowed)
     * @param model             model id; check the provider's current list, ids change
     * @param apiKey            from the DBLENS_DEMO_LLM_KEY environment variable; never logged
     * @param trustForwardedFor use X-Forwarded-For for per-visitor limits (only behind a trusted proxy)
     * @param clientIpHeader    a header set by the hosting platform's edge with the visitor's address, which
     *                          clients cannot forge (e.g. True-Client-IP behind Cloudflare, as on Render);
     *                          takes precedence over X-Forwarded-For
     */
    public record Demo(
            String provider,
            String baseUrl,
            String model,
            String apiKey,
            @Min(1) @Max(1000) int perClientDaily,
            @Min(1) @Max(1_000_000) int globalDaily,
            boolean trustForwardedFor,
            String clientIpHeader) {

        /** The demo is offered only when a provider, model and key are all configured. */
        public boolean configured() {
            return notBlank(provider) && notBlank(model) && (notBlank(apiKey) || "OLLAMA".equalsIgnoreCase(provider));
        }

        private static boolean notBlank(String s) {
            return s != null && !s.isBlank();
        }

        /** Never print the key. */
        @Override
        public String toString() {
            return "Demo[provider=" + provider + ", model=" + model + ", apiKey=" + (notBlank(apiKey) ? "***" : "none") + "]";
        }
    }
}
