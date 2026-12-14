package dev.dblens.explain.llm;

import java.util.List;

/** A chat-completion backend. Implementations must never log or expose the API key. */
public interface LlmProvider {

    /** Short display name, e.g. "Groq". */
    String name();

    LlmResponse complete(LlmRequest request);

    /** Model ids the provider currently offers, for the settings page. */
    List<String> listModels();
}
