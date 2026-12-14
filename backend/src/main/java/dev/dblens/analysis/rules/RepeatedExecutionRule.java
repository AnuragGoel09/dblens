package dev.dblens.analysis.rules;

import dev.dblens.analysis.AnalysisRule;
import dev.dblens.analysis.AnalyzerThresholds;
import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.Evidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.NodeStats;
import dev.dblens.analysis.PlanContext;
import dev.dblens.analysis.Severity;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.List;

/**
 * Work repeated once per row: the inner side of a nested loop ({@code nested-loop-repeated-inner}) and
 * correlated subqueries ({@code subplan-per-row}).
 */
public final class RepeatedExecutionRule implements AnalysisRule {

    public static final String NESTED_LOOP_ID = "nested-loop-repeated-inner";
    public static final String SUBPLAN_ID = "subplan-per-row";

    @Override
    public String id() {
        return NESTED_LOOP_ID;
    }

    @Override
    public List<Finding> evaluate(PlanContext ctx) {
        AnalyzerThresholds t = ctx.thresholds();
        List<Finding> findings = new ArrayList<>();
        for (PlanNode node : ctx.nodes()) {
            if ("Nested Loop".equals(node.nodeType()) && node.children().size() == 2) {
                Finding f = nestedLoop(node, node.children().get(0), node.children().get(1), ctx, t);
                if (f != null) {
                    findings.add(f);
                }
            }
            if ("SubPlan".equals(node.parentRelationship())) {
                Finding f = subPlan(node, ctx, t);
                if (f != null) {
                    findings.add(f);
                }
            }
        }
        return findings;
    }

    private Finding nestedLoop(PlanNode join, PlanNode outer, PlanNode inner, PlanContext ctx, AnalyzerThresholds t) {
        Long loops = inner.actuals() == null ? null : inner.actuals().loops();
        if (loops == null || loops < t.repeatedMinLoops()) {
            return null;
        }
        NodeStats innerStats = ctx.stats(inner);
        Double innerShare = share(innerStats, ctx);
        if (innerShare != null && innerShare < t.significantTimeShare()) {
            return null;
        }

        boolean innerSeqScan = "Seq Scan".equals(inner.nodeType());
        Double outerEstimated = outer.estimates().planRows();
        Double outerActual = outer.actuals() == null ? null : outer.actuals().totalRows();
        boolean outerMisestimated = outerEstimated != null && outerActual != null
                && Math.max(outerEstimated, outerActual) / Math.max(1, Math.min(outerEstimated, outerActual)) >= t.misestimateRatio();

        List<Evidence> evidence = new ArrayList<>();
        evidence.add(new Evidence(inner.id(), "Inner side executions (loops)", loops));
        if (innerStats.inclusiveTimeMs() != null) {
            evidence.add(new Evidence(inner.id(), "Inner side total time (ms)", round(innerStats.inclusiveTimeMs())));
        }
        if (outerEstimated != null) {
            evidence.add(new Evidence(outer.id(), "Outer rows estimated", outerEstimated));
        }
        if (outerActual != null) {
            evidence.add(new Evidence(outer.id(), "Outer rows actual", outerActual));
        }

        String explanation = String.format("The inner side (%s) ran %s times, once for each row from the outer side (%s)%s.",
                Text.describe(inner), Text.count(loops), Text.describe(outer),
                innerShare != null ? String.format(", and accounts for %s of execution time", Text.percent(innerShare)) : "");

        String investigation;
        if (outerMisestimated) {
            investigation = String.format("The planner expected about %s outer rows but got %s. With an accurate estimate it "
                    + "would likely choose a hash or merge join. Fix the estimate first (see the row-estimate finding, if any, "
                    + "and run ANALYZE on the outer table).", Text.count(outerEstimated), Text.count(outerActual));
        } else if (innerSeqScan) {
            investigation = "Each execution of the inner side scans " + inner.relationName() + " in full. An index on the "
                    + "join column of " + inner.relationName() + " would turn each loop into a quick index lookup.";
        } else {
            investigation = "The outer row estimate was accurate, so this was a deliberate choice by the planner. For a large "
                    + "outer input a hash join can be cheaper; to compare, run the query in a test session with "
                    + "SET enable_nestloop = off (never change it globally).";
        }
        String limitations = "Nested loops with an indexed inner side are efficient for small outer inputs. EXPLAIN ANALYZE "
                + "adds timing overhead to every loop, which inflates the time of nodes executed many times.";

        Severity severity = innerSeqScan || outerMisestimated ? Severity.WARNING : Severity.INFO;
        return new Finding(NESTED_LOOP_ID, severity, outerMisestimated || innerSeqScan ? Confidence.HIGH : Confidence.MEDIUM,
                String.format("Nested loop runs its inner side %s times", Text.count(loops)),
                explanation, List.of(join.id(), inner.id()), evidence, investigation, limitations);
    }

    private Finding subPlan(PlanNode node, PlanContext ctx, AnalyzerThresholds t) {
        Long loops = node.actuals() == null ? null : node.actuals().loops();
        if (loops == null || loops < t.repeatedMinLoops()) {
            return null;
        }
        NodeStats stats = ctx.stats(node);
        Double share = share(stats, ctx);
        List<Evidence> evidence = new ArrayList<>();
        evidence.add(new Evidence(node.id(), "Subplan", node.subplanName()));
        evidence.add(new Evidence(node.id(), "Executions (loops)", loops));
        if (stats.inclusiveTimeMs() != null) {
            evidence.add(new Evidence(node.id(), "Total time across executions (ms)", round(stats.inclusiveTimeMs())));
        }
        String name = node.subplanName() != null ? node.subplanName() : "A subplan";
        String explanation = String.format("%s (a correlated subquery) is executed once per row of the outer query: %s times%s.",
                name, Text.count(loops),
                share != null ? String.format(", taking %s of execution time", Text.percent(share)) : "");
        String investigation = "Rewriting the subquery as a JOIN, or a LATERAL join with GROUP BY, lets PostgreSQL "
                + "compute the result for all rows in one pass instead of once per row.";
        String limitations = "Fine when the outer query returns few rows or each execution is very cheap (for example a "
                + "single index lookup).";
        boolean significant = share != null && share >= t.significantTimeShare();
        return new Finding(SUBPLAN_ID, significant ? Severity.WARNING : Severity.INFO, Confidence.HIGH,
                String.format("Correlated subquery runs %s times", Text.count(loops)),
                explanation, List.of(node.id()), evidence, investigation, limitations);
    }

    private static Double share(NodeStats stats, PlanContext ctx) {
        Double exec = ctx.plan().executionTimeMs();
        if (stats.inclusiveTimeMs() == null || !stats.timingPrecise() || exec == null || exec <= 0) {
            return null;
        }
        return Math.min(1.0, stats.inclusiveTimeMs() / exec);
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
