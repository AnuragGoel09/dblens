package dev.dblens.explain.llm;

import com.fasterxml.jackson.databind.JsonNode;

/** A function the model may call, described by a JSON Schema for its arguments. */
public record ToolSpec(String name, String description, JsonNode parameters) {}
