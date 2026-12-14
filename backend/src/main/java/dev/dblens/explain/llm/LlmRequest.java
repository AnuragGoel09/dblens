package dev.dblens.explain.llm;

import java.util.List;

/**
 * @param jsonResponse ask the provider for a JSON object response (OpenAI "response_format"); the
 *                     provider retries without it if the endpoint doesn't support it
 */
public record LlmRequest(String model, List<ChatMessage> messages, double temperature, int maxTokens, boolean jsonResponse) {

    public LlmRequest {
        messages = List.copyOf(messages);
    }
}
