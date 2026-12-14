package dev.dblens.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/v1/plans/compare}: two EXPLAIN (FORMAT JSON) outputs of the same query, before
 * and after a change, each as JSON or as the raw pasted text.
 */
public record CompareRequest(
        @NotNull(message = "is required") JsonNode before,
        @NotNull(message = "is required") JsonNode after) {}
