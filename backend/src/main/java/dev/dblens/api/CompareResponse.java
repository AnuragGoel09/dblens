package dev.dblens.api;

import dev.dblens.comparison.PlanComparison;

/** Both plans analyzed as by {@code /plans/analyze}, and what changed between them. */
public record CompareResponse(AnalysisResponse before, AnalysisResponse after, PlanComparison comparison) {}
