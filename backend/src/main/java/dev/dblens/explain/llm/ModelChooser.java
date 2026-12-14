package dev.dblens.explain.llm;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Picks a chat model from a provider's live model list when the configured one isn't available.
 * Providers retire models often, so a hard-coded id eventually stops working; this keeps the free demo
 * running without manual changes.
 */
public final class ModelChooser {

    /** Preferred general-purpose chat models, best first. Ids that don't exist are simply skipped. */
    static final List<String> PREFERRED = List.of(
            "llama-3.3-70b-versatile", "openai/gpt-oss-120b", "openai/gpt-oss-20b", "llama-3.1-8b-instant");

    /** Families that are chat models. */
    private static final Pattern CHAT = Pattern.compile("llama|gpt|gemma|qwen|mistral|mixtral|deepseek|kimi|gemini|claude");

    /** Models that are not general chat models: speech, safety classifiers, embeddings, agentic systems. */
    private static final Pattern NOT_CHAT = Pattern.compile(
            "whisper|tts|speech|audio|guard|embed|moderation|orpheus|playai|compound|vision-only|image|realtime|transcribe");

    private ModelChooser() {}

    /**
     * The configured model if available, otherwise the best available chat model, or empty if the list
     * has nothing usable.
     */
    public static Optional<String> choose(String configured, List<String> available) {
        if (available == null || available.isEmpty()) {
            return Optional.empty();
        }
        if (configured != null && available.contains(configured)) {
            return Optional.of(configured);
        }
        for (String preferred : PREFERRED) {
            if (available.contains(preferred)) {
                return Optional.of(preferred);
            }
        }
        return available.stream()
                .filter(id -> CHAT.matcher(id.toLowerCase(Locale.ROOT)).find())
                .filter(id -> !NOT_CHAT.matcher(id.toLowerCase(Locale.ROOT)).find())
                .sorted()
                .findFirst();
    }
}
