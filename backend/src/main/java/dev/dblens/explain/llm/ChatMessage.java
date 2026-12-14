package dev.dblens.explain.llm;

/** One message in a chat-completion request. Role is "system", "user" or "assistant". */
public record ChatMessage(String role, String content) {

    public static ChatMessage system(String content) {
        return new ChatMessage("system", content);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage("user", content);
    }
}
