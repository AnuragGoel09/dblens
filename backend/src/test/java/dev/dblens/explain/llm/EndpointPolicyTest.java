package dev.dblens.explain.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import org.junit.jupiter.api.Test;

class EndpointPolicyTest {

    private final EndpointPolicy publicServer = new EndpointPolicy(false);
    private final EndpointPolicy selfHosted = new EndpointPolicy(true);

    @Test
    void cloudPresetsUseTheirOfficialUrls() {
        assertEquals(URI.create("https://api.groq.com/openai/v1"), publicServer.resolve(ProviderPreset.GROQ, null));
        assertEquals(URI.create("https://generativelanguage.googleapis.com/v1beta/openai"), publicServer.resolve(ProviderPreset.GEMINI, ""));
    }

    @Test
    void publicServerRefusesAnythingThatCouldReachInternalServices() {
        assertEquals(LlmException.Kind.CONFIGURATION,
                assertThrows(LlmException.class, () -> publicServer.resolve(ProviderPreset.GROQ, "http://169.254.169.254")).kind());
        assertThrows(LlmException.class, () -> publicServer.resolve(ProviderPreset.OLLAMA, null));
        assertThrows(LlmException.class, () -> publicServer.resolve(ProviderPreset.CUSTOM, "https://example.test/v1"));
    }

    @Test
    void selfHostedServerAllowsOllamaAndCustomEndpoints() {
        assertEquals(URI.create("http://localhost:11434/v1"), selfHosted.resolve(ProviderPreset.OLLAMA, null));
        assertEquals(URI.create("http://host.docker.internal:11434/v1"),
                selfHosted.resolve(ProviderPreset.OLLAMA, "http://host.docker.internal:11434/v1/"));
        assertEquals(URI.create("https://llm.internal.test/v1"), selfHosted.resolve(ProviderPreset.CUSTOM, "https://llm.internal.test/v1"));
    }

    @Test
    void rejectsMalformedUrlsAndEmbeddedCredentials() {
        assertThrows(LlmException.class, () -> selfHosted.resolve(ProviderPreset.CUSTOM, "ftp://x"));
        assertThrows(LlmException.class, () -> selfHosted.resolve(ProviderPreset.CUSTOM, "not a url"));
        assertThrows(LlmException.class, () -> selfHosted.resolve(ProviderPreset.CUSTOM, "https://user:pass@x.test/v1"));
        assertThrows(LlmException.class, () -> selfHosted.resolve(ProviderPreset.CUSTOM, null));
        assertThrows(LlmException.class, () -> selfHosted.resolve(null, null));
    }
}
