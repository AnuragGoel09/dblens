package dev.dblens.explain.llm;

import java.util.List;

/**
 * @param jsonResponse    ask the provider for a JSON object response (OpenAI "response_format"); the
 *                        provider retries without it if the endpoint doesn't support it
 * @param tools           functions the model may call; empty for a plain completion
 * @param reasoningEffort "low", "medium" or "high" for reasoning models that accept it, else null; dropped
 *                        on retry if the endpoint rejects it
 */
public record LlmRequest(String model, List<ChatMessage> messages, double temperature, int maxTokens, boolean jsonResponse,
                         List<ToolSpec> tools, String reasoningEffort) {

    public LlmRequest {
        messages = List.copyOf(messages);
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    public LlmRequest(String model, List<ChatMessage> messages, double temperature, int maxTokens, boolean jsonResponse) {
        this(model, messages, temperature, maxTokens, jsonResponse, List.of(), null);
    }
}
