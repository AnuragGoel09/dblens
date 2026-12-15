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
import java.util.Comparator;
import java.util.List;

/** Rules about where execution time goes. */
public final class TimeRules {

    private TimeRules() {}

    /** The statement as a whole is slow. */
    public static final class SlowExecution implements AnalysisRule {

        @Override
        public String id() {
            return "slow-execution";
        }

        @Override
        public List<Finding> evaluate(PlanContext ctx) {
            Double exec = ctx.plan().executionTimeMs();
            AnalyzerThresholds t = ctx.thresholds();
            if (exec == null || exec < t.slowExecutionMs()) {
                return List.of();
            }
            Severity severity = exec >= t.verySlowExecutionMs() ? Severity.CRITICAL : Severity.WARNING;
            return List.of(new Finding(id(), severity, Confidence.HIGH,
                    "Query took " + Text.ms(exec),
                    "Execution took " + Text.ms(exec) + " (excluding planning).",
                    List.of(), List.of(new Evidence(null, "Execution time (ms)", exec)),
                    "Start with the operations that take the largest share of time, listed in the other findings and "
                            + "highlighted in the plan.",
                    "Timings include EXPLAIN ANALYZE's own overhead and depend on caching and concurrent load; compare "
                            + "several runs before drawing conclusions."));
        }
    }

    /** Operations that dominate execution time by themselves (excluding their children). */
    public static final class Hotspot implements AnalysisRule {

        @Override
        public String id() {
            return "time-hotspot";
        }

        @Override
        public List<Finding> evaluate(PlanContext ctx) {
            Double exec = ctx.plan().executionTimeMs();
            if (ctx.nodes().size() < 2 || exec == null || exec < ctx.thresholds().hotspotMinExecutionMs()) {
                return List.of();
            }
            double min = ctx.thresholds().hotspotTimeShare();
            List<PlanNode> hot = ctx.nodes().stream()
                    .filter(n -> ctx.stats(n).timingPrecise())
                    .filter(n -> ctx.stats(n).selfTimeShare() != null && ctx.stats(n).selfTimeShare() >= min)
                    .sorted(Comparator.comparingDouble((PlanNode n) -> ctx.stats(n).selfTimeShare()).reversed())
                    .limit(2)
                    .toList();
            List<Finding> findings = new ArrayList<>();
            for (int i = 0; i < hot.size(); i++) {
                PlanNode node = hot.get(i);
                NodeStats s = ctx.stats(node);
                String rank = i == 0 ? "the largest" : "the second-largest";
                findings.add(new Finding(id(), Severity.INFO, Confidence.MEDIUM,
                        String.format("%s takes %s of execution time", Text.describe(node), Text.percent(s.selfTimeShare())),
                        String.format("%s spends %s in the operation itself (excluding its child operations), %s "
                                + "share of this query's time.", Text.describe(node), Text.ms(s.selfTimeMs()), rank),
                        List.of(node.id()),
                        List.of(new Evidence(node.id(), "Self time (ms)", Math.round(s.selfTimeMs() * 1000) / 1000.0),
                                new Evidence(node.id(), "Share of execution time", Math.round(s.selfTimeShare() * 1000) / 1000.0)),
                        "Optimizing this operation has the biggest potential payoff. Check the other findings for this node.",
                        "Self time is derived by subtracting the children's time and is approximate for parallel plans "
                                + "and subplans."));
            }
            return findings;
        }
    }
}
