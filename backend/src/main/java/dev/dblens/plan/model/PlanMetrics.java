package dev.dblens.plan.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Plan-wide figures for the summary cards.
 *
 * <p>Totals come from the root node because PostgreSQL's per-node costs and buffer counts already
 * include all child nodes. Summing nodes would count the same work several times.
 *
 * @param totalCost         root total cost (planner units; not comparable across environments)
 * @param estimatedRows     root estimated rows
 * @param actualRows        rows the statement returned (root rows × loops)
 * @param sharedHitBlocks   execution shared-buffer hits (excludes planning)
 * @param sharedReadBlocks  execution shared-buffer reads from disk or OS cache
 * @param tempReadBlocks    temporary-file blocks read
 * @param tempWrittenBlocks temporary-file blocks written
 * @param unavailable       names of metrics the input does not contain
 */
public record PlanMetrics(
        int nodeCount,
        int maxDepth,
        Double planningTimeMs,
        Double executionTimeMs,
        Double totalCost,
        Double estimatedRows,
        Double actualRows,
        Long sharedHitBlocks,
        Long sharedReadBlocks,
        Long tempReadBlocks,
        Long tempWrittenBlocks,
        List<String> unavailable) {

    public static PlanMetrics of(ParsedPlan plan) {
        PlanNode root = plan.root();
        int[] count = {0};
        int[] depth = {0};
        root.walk(n -> {
            count[0]++;
            depth[0] = Math.max(depth[0], n.depth());
        });

        Actuals actuals = root.actuals();
        Buffers buffers = root.buffers();
        PlanMetrics metrics = new PlanMetrics(
                count[0],
                depth[0],
                plan.planningTimeMs(),
                plan.executionTimeMs(),
                root.estimates().totalCost(),
                root.estimates().planRows(),
                actuals == null ? null : actuals.totalRows(),
                buffers == null ? null : buffers.sharedHit(),
                buffers == null ? null : buffers.sharedRead(),
                buffers == null ? null : buffers.tempRead(),
                buffers == null ? null : buffers.tempWritten(),
                List.of());
        return metrics.withUnavailable();
    }

    private PlanMetrics withUnavailable() {
        List<String> missing = new ArrayList<>();
        if (planningTimeMs == null) missing.add("planningTimeMs");
        if (executionTimeMs == null) missing.add("executionTimeMs");
        if (totalCost == null) missing.add("totalCost");
        if (estimatedRows == null) missing.add("estimatedRows");
        if (actualRows == null) missing.add("actualRows");
        if (sharedHitBlocks == null) missing.add("sharedHitBlocks");
        if (sharedReadBlocks == null) missing.add("sharedReadBlocks");
        if (tempReadBlocks == null) missing.add("tempReadBlocks");
        if (tempWrittenBlocks == null) missing.add("tempWrittenBlocks");
        return new PlanMetrics(nodeCount, maxDepth, planningTimeMs, executionTimeMs, totalCost,
                estimatedRows, actualRows, sharedHitBlocks, sharedReadBlocks, tempReadBlocks,
                tempWrittenBlocks, List.copyOf(missing));
    }
}
