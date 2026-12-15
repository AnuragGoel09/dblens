package dev.dblens.analysis;

import dev.dblens.analysis.rules.CteMostlyUnusedRule;
import dev.dblens.analysis.rules.DiskReadsRule;
import dev.dblens.analysis.rules.DiskSpillRule;
import dev.dblens.analysis.rules.FilterDiscardsRowsRule;
import dev.dblens.analysis.rules.LimitedInputRule;
import dev.dblens.analysis.rules.RepeatedExecutionRule;
import dev.dblens.analysis.rules.RowMisestimateRule;
import dev.dblens.analysis.rules.TimeRules;
import dev.dblens.plan.model.ParsedPlan;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Runs the deterministic rules over a parsed plan. No AI and no database access: every finding is
 * derived from values in the plan. Thread-safe and free of framework dependencies.
 */
public final class PlanAnalyzer {

    private final List<AnalysisRule> rules;
    private final AnalyzerThresholds thresholds;

    public PlanAnalyzer() {
        this(AnalyzerThresholds.DEFAULT);
    }

    public PlanAnalyzer(AnalyzerThresholds thresholds) {
        this(thresholds, List.of(
                new TimeRules.SlowExecution(),
                new CteMostlyUnusedRule(),
                new DiskSpillRule(),
                new RepeatedExecutionRule(),
                new FilterDiscardsRowsRule(),
                new RowMisestimateRule(),
                new DiskReadsRule(),
                new TimeRules.Hotspot(),
                new LimitedInputRule()));
    }

    public PlanAnalyzer(AnalyzerThresholds thresholds, List<AnalysisRule> rules) {
        this.thresholds = thresholds;
        this.rules = List.copyOf(rules);
    }

    public AnalysisResult analyze(ParsedPlan plan) {
        PlanContext ctx = new PlanContext(plan, thresholds);
        List<Finding> findings = new ArrayList<>();
        for (AnalysisRule rule : rules) {
            findings.addAll(rule.evaluate(ctx));
        }
        Map<String, NodeStats> stats = ctx.allStats();
        // Most severe first; within a severity, the finding whose nodes take the most time first.
        findings.sort(Comparator.comparing(Finding::severity).reversed()
                .thenComparing(Comparator.comparingDouble((Finding f) -> maxShare(f, stats)).reversed()));
        return new AnalysisResult(findings, stats);
    }

    private static double maxShare(Finding f, Map<String, NodeStats> stats) {
        double max = 0;
        for (String id : f.nodeIds()) {
            NodeStats s = stats.get(id);
            if (s != null && s.selfTimeShare() != null) {
                max = Math.max(max, s.selfTimeShare());
            }
        }
        return max;
    }
}
