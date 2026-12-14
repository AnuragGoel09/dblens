package dev.dblens.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/plans/analyze}.
 *
 * @param plan  the EXPLAIN (FORMAT JSON) output, either as JSON or as the raw text the user pasted
 *              (a JSON string; psql's aligned output is accepted)
 * @param query optional SQL text for display only. DBLens never executes it.
 */
public record AnalyzeRequest(
        @NotNull(message = "is required") JsonNode plan,
        @Size(max = 100_000, message = "must be at most 100,000 characters") String query) {}
