package dev.dblens.explain.llm;

import java.util.List;

/**
 * The model's reply and the model that produced it (as reported by the provider).
 *
 * @param text      the answer; may be null when the model only asked for tool calls
 * @param toolCalls functions the model wants called before it answers
 */
public record LlmResponse(String text, String model, List<ToolCall> toolCalls) {

    public LlmResponse {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public LlmResponse(String text, String model) {
        this(text, model, List.of());
    }
}
