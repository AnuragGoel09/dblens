package dev.dblens.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /api/v1/plans/report}: a plan to analyze and render as Markdown.
 *
 * @param title     heading for the report (e.g. the analysis's name); optional
 * @param anonymize replace table, column and index names and literal values with placeholders
 */
public record ReportRequest(
        @NotNull(message = "is required") JsonNode plan,
        @Size(max = 200) String title,
        Boolean anonymize) {}
