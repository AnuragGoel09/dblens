package dev.dblens.api;

import dev.dblens.config.AiProperties;
import dev.dblens.explain.llm.LlmException;
import dev.dblens.explain.llm.LlmProvider;
import dev.dblens.explain.llm.ModelChooser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Keeps the free demo working when the configured model is retired or unavailable to the key: on the
 * first "unknown model" error it fetches the provider's live model list and switches to a suitable chat
 * model. The choice is cached for a few hours, then re-checked.
 */
@Component
public class DemoModelResolver {

    private static final Logger log = LoggerFactory.getLogger(DemoModelResolver.class);
    static final Duration RECHECK_AFTER = Duration.ofHours(6);

    private final AiProperties properties;
    private final Clock clock;
    private String resolved;
    private Instant resolvedAt;

    @Autowired
    public DemoModelResolver(AiProperties properties) {
        this(properties, Clock.systemUTC());
    }

    DemoModelResolver(AiProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** The model to use now: the configured one, or a previously found replacement. */
    public synchronized String current() {
        if (resolved != null && resolvedAt.plus(RECHECK_AFTER).isAfter(clock.instant())) {
            return resolved;
        }
        resolved = null;
        return properties.demo().model();
    }

    /**
     * Called after the provider rejected {@code failedModel}. Returns a different available model, or
     * null if there is none (the original error should then be shown).
     */
    public synchronized String replacementFor(String failedModel, LlmProvider provider) {
        try {
            String choice = ModelChooser.choose(null, provider.listModels().stream()
                    .filter(id -> !id.equals(failedModel)).toList()).orElse(null);
            if (choice != null) {
                log.warn("Demo model '{}' is not available from {}; using '{}'. Set DBLENS_DEMO_LLM_MODEL to a current model.",
                        failedModel, provider.name(), choice);
                resolved = choice;
                resolvedAt = clock.instant();
            }
            return choice;
        } catch (LlmException e) {
            log.warn("Could not list models from {} to replace '{}': {}", provider.name(), failedModel, e.kind());
            return null;
        }
    }
}
