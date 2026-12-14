package dev.dblens.analysis.rules;

import dev.dblens.analysis.AnalysisRule;
import dev.dblens.analysis.AnalyzerThresholds;
import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.Evidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.PlanContext;
import dev.dblens.analysis.Severity;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Estimated and actual row counts that differ by a large factor. Misestimates propagate upwards, so
 * only the node where a misestimate originates is reported, not every ancestor that inherits it.
 */
public final class RowMisestimateRule implements AnalysisRule {

    private enum Direction { UNDER, OVER }

    @Override
    public String id() {
        return "row-misestimate";
    }

    @Override
    public List<Finding> evaluate(PlanContext ctx) {
        AnalyzerThresholds t = ctx.thresholds();
        Map<String, Direction> flagged = new HashMap<>();
        List<Finding> findings = new ArrayList<>();
        visit(ctx.plan().root(), ctx, t, flagged, findings);
        return findings;
    }

    /** Post-order: children first, so the originating node is found before its ancestors. */
    private void visit(PlanNode node, PlanContext ctx, AnalyzerThresholds t,
                       Map<String, Direction> flagged, List<Finding> findings) {
        for (PlanNode child : node.children()) {
            visit(child, ctx, t, flagged, findings);
        }
        Double estimated = node.estimates().planRows();
        if (node.actuals() == null || node.actuals().rows() == null || node.actuals().loops() == null
                || node.actuals().neverExecuted() || estimated == null) {
            return;
        }
        double actual = node.actuals().rows();
        long loops = node.actuals().loops();
        double ratio = Math.max(estimated, actual) / Math.max(1.0, Math.min(estimated, actual));
        double rowDifference = Math.abs(actual - estimated) * loops;
        if (ratio < t.misestimateRatio() || rowDifference < t.misestimateMinRows()) {
            return;
        }
        Direction direction = actual > estimated ? Direction.UNDER : Direction.OVER;
        // A Limit stops reading early, so fewer actual rows than estimated below it is expected.
        if (direction == Direction.OVER && ctx.hasAncestor(node, "Limit")) {
            return;
        }
        boolean inherited = node.children().stream().anyMatch(c -> flagged.get(c.id()) == direction);
        flagged.put(node.id(), direction);
        if (inherited) {
            return;
        }
        findings.add(finding(node, estimated, actual, loops, ratio, direction));
    }

    private Finding finding(PlanNode node, double estimated, double actual, long loops, double ratio,
                            Direction direction) {
        String where = Text.describe(node);
        String relation = node.relationName() != null ? node.relationName() : "the tables involved";
        String filter = Text.string(node, "Filter");
        String cond = filter != null ? filter : firstNonNull(Text.string(node, "Index Cond"),
                Text.string(node, "Hash Cond"), Text.string(node, "Join Filter"), Text.string(node, "Merge Cond"));

        List<Evidence> evidence = new ArrayList<>();
        evidence.add(new Evidence(node.id(), "Estimated rows (per loop)", estimated));
        evidence.add(new Evidence(node.id(), "Actual rows (per loop)", actual));
        if (loops > 1) {
            evidence.add(new Evidence(node.id(), "Loops", loops));
        }
        if (cond != null) {
            evidence.add(new Evidence(node.id(), "Condition", cond));
        }

        String explanation = String.format("PostgreSQL expected about %s rows from %s but got %s, %s %s than estimated%s.",
                Text.count(estimated), where, Text.count(actual), Text.ratio(ratio),
                direction == Direction.UNDER ? "more" : "fewer",
                loops > 1 ? " (per loop, over " + Text.count(loops) + " loops)" : "");

        String investigation = "Run ANALYZE on " + relation + " to refresh statistics and compare the plan again. "
                + "If the estimate stays wrong, the condition may combine correlated columns or use an expression "
                + "the planner can't estimate (it then falls back to a default selectivity). Extended statistics "
                + "(CREATE STATISTICS, including on expressions in PostgreSQL 14+) or a higher statistics target "
                + "for the columns involved can help.";

        String limitations = "A misestimate only matters when it changes the plan: the join method, join order or "
                + "memory sizing of nodes above it. If this part of the plan is fast, the misestimate may be harmless.";

        Severity severity = ratio >= 100 ? Severity.WARNING : Severity.INFO;
        String title = String.format("Row estimate off by %s on %s", Text.ratio(ratio), where);
        return new Finding(id(), severity, Confidence.HIGH, title, explanation, List.of(node.id()), evidence,
                investigation, limitations);
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... values) {
        for (T v : values) {
            if (v != null) {
                return v;
            }
        }
        return null;
    }
}
