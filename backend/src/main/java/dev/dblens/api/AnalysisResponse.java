package dev.dblens.api;

import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanMetrics;
import dev.dblens.plan.model.PlanNode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Result of analyzing one plan. Nothing here is stored on the server; {@code analysisId} only lets
 * the browser refer to this result in its local history.
 *
 * <p>{@code findings} and {@code recommendations} are empty until the deterministic analyzer lands
 * (PR 3); they are part of the contract now so clients don't change shape later.
 */
public record AnalysisResponse(
        UUID analysisId,
        Summary summary,
        Metrics metrics,
        PlanNode plan,
        List<Object> findings,
        List<Object> recommendations) {

    public static AnalysisResponse of(ParsedPlan plan) {
        PlanMetrics m = PlanMetrics.of(plan);
        return new AnalysisResponse(
                UUID.randomUUID(),
                new Summary(m.nodeCount(), m.maxDepth(), plan.root().nodeType(), plan.capabilities(),
                        plan.settings(), m.unavailable()),
                new Metrics(m.planningTimeMs(), m.executionTimeMs(), m.totalCost(), m.estimatedRows(),
                        m.actualRows(), m.sharedHitBlocks(), m.sharedReadBlocks(), m.tempReadBlocks(),
                        m.tempWrittenBlocks()),
                plan.root(),
                List.of(),
                List.of());
    }

    public record Summary(
            int nodeCount,
            int maxDepth,
            String rootNodeType,
            ParsedPlan.Capabilities capabilities,
            Map<String, String> settings,
            List<String> unavailableMetrics) {}

    /** Plan-wide values. A metric absent from the input is omitted, never reported as zero. */
    public record Metrics(
            Double planningTimeMs,
            Double executionTimeMs,
            Double totalCost,
            Double estimatedRows,
            Double actualRows,
            Long sharedHitBlocks,
            Long sharedReadBlocks,
            Long tempReadBlocks,
            Long tempWrittenBlocks) {}
}
