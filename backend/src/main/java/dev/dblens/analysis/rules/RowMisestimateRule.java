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
        findings.add(finding(node, ctx, estimated, actual, loops, ratio, direction));
    }

    private Finding finding(PlanNode node, PlanContext ctx, double estimated, double actual, long loops, double ratio,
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

        String cteName = "CTE Scan".equals(node.nodeType()) ? Text.string(node, "CTE Name") : null;
        String investigation = cteName != null ? cteInvestigation(node, ctx, cteName, filter, evidence)
                : "Run ANALYZE on " + relation + " to refresh statistics and compare the plan again. "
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

    /**
     * PostgreSQL keeps no statistics on a CTE's output, so a condition applied to it is estimated with a
     * fixed default selectivity and ANALYZE cannot improve it. The most common default, for an equality
     * condition, is 0.5% (DEFAULT_EQ_SEL); when the estimate matches it exactly, the finding says so.
     */
    private static String cteInvestigation(PlanNode node, PlanContext ctx, String cteName, String filter,
                                           List<Evidence> evidence) {
        String defaultNote = "";
        PlanNode def = ctx.cteDefinition(cteName);
        Double cteEstimate = def == null ? null : def.estimates().planRows();
        Double estimate = node.estimates().planRows();
        if (filter != null && cteEstimate != null && estimate != null && cteEstimate >= 200
                && Math.abs(estimate - Math.round(cteEstimate * DEFAULT_EQ_SEL)) <= 1) {
            evidence.add(new Evidence(def.id(), "Estimated rows of the CTE", cteEstimate));
            defaultNote = String.format(" Here %s is exactly 0.5%% of the %s rows estimated for the CTE: PostgreSQL's "
                    + "default guess for an equality condition it has no statistics for.",
                    Text.count(estimate), Text.count(cteEstimate));
        }
        return "This scan reads the CTE " + cteName + ", and PostgreSQL keeps no statistics on a CTE's result, so it "
                + "estimates conditions on it with a fixed default selectivity. Running ANALYZE will not change this "
                + "estimate." + defaultNote + " Better estimates come from applying the condition inside the CTE, where "
                + "the planner can use the table's statistics, or from letting PostgreSQL inline the CTE (AS NOT "
                + "MATERIALIZED, PostgreSQL 12+).";
    }

    private static final double DEFAULT_EQ_SEL = 0.005;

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
