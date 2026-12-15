package dev.dblens.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body of {@code POST /api/v1/plans/compare/report}: two plans to compare and render as Markdown. */
public record CompareReportRequest(
        @NotNull(message = "is required") JsonNode before,
        @NotNull(message = "is required") JsonNode after,
        @Size(max = 200) String title,
        Boolean anonymize) {}
