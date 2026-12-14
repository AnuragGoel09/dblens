package dev.dblens.explain.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ModelChooserTest {

    @Test
    void keepsTheConfiguredModelWhenAvailable() {
        assertEquals(Optional.of("my-model"), ModelChooser.choose("my-model", List.of("other", "my-model")));
    }

    @Test
    void fallsBackToAPreferredChatModel() {
        assertEquals(Optional.of("openai/gpt-oss-120b"),
                ModelChooser.choose("retired-model", List.of("whisper-large-v3", "openai/gpt-oss-20b", "openai/gpt-oss-120b")));
    }

    @Test
    void otherwisePicksAnyChatModelButNeverSpeechSafetyOrSystems() {
        assertEquals(Optional.of("qwen/qwen3-32b"), ModelChooser.choose(null, List.of(
                "whisper-large-v3-turbo", "meta-llama/llama-guard-4-12b", "groq/compound", "playai-tts", "qwen/qwen3-32b")));
        assertTrue(ModelChooser.choose(null, List.of("whisper-large-v3", "llama-prompt-guard-2-86m")).isEmpty());
        assertTrue(ModelChooser.choose("x", List.of()).isEmpty());
    }
}
