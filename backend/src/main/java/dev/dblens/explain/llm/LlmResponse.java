package dev.dblens.explain.llm;

/** The model's text reply and the model that produced it (as reported by the provider). */
public record LlmResponse(String text, String model) {}
