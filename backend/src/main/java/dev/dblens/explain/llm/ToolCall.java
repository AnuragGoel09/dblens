package dev.dblens.explain.llm;

/**
 * A function call the model asked for.
 *
 * @param id        the provider's id, echoed back with the result
 * @param arguments the raw JSON arguments as the model wrote them (may be invalid)
 */
public record ToolCall(String id, String name, String arguments) {}
