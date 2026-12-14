package dev.dblens.explain.llm;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * One message in a chat-completion request. Role is "system", "user", "assistant" or "tool".
 *
 * @param toolCalls  for an assistant message: the functions it asked to call
 * @param toolCallId for a tool message: the call it answers
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ChatMessage(String role, String content, List<ToolCall> toolCalls, String toolCallId) {

    public ChatMessage {
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public ChatMessage(String role, String content) {
        this(role, content, List.of(), null);
    }

    public static ChatMessage system(String content) {
        return new ChatMessage("system", content);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage("user", content);
    }

    public static ChatMessage assistant(String content) {
        return new ChatMessage("assistant", content);
    }

    public static ChatMessage assistantCalls(String content, List<ToolCall> calls) {
        return new ChatMessage("assistant", content, calls, null);
    }

    public static ChatMessage toolResult(String toolCallId, String content) {
        return new ChatMessage("tool", content, List.of(), toolCallId);
    }
}
