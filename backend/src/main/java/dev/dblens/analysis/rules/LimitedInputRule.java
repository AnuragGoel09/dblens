package dev.dblens.analysis.rules;

import dev.dblens.analysis.AnalysisRule;
import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.PlanContext;
import dev.dblens.analysis.Severity;
import dev.dblens.plan.model.ParsedPlan.Capabilities;
import java.util.List;

/** Tells the user which checks could not run because the plan lacks ANALYZE, TIMING or BUFFERS data. */
public final class LimitedInputRule implements AnalysisRule {

    @Override
    public String id() {
        return "limited-input";
    }

    @Override
    public List<Finding> evaluate(PlanContext ctx) {
        Capabilities c = ctx.plan().capabilities();
        String title;
        String explanation;
        if (!c.actuals()) {
            title = "Estimates only: most checks need EXPLAIN ANALYZE";
            explanation = "This plan has the planner's estimates but no measured rows, times or buffers, so DBLens can't "
                    + "check row estimates, filters, loops, disk spills or where time goes.";
        } else if (!c.timing()) {
            title = "No timings: captured with TIMING OFF";
            explanation = "Row counts are available but per-node times are not, so DBLens can't tell where time goes.";
        } else if (!c.buffers()) {
            title = "No buffer statistics: add BUFFERS";
            explanation = "Without BUFFERS, DBLens can't see how much data each operation read from cache or disk.";
        } else {
            return List.of();
        }
        return List.of(new Finding(id(), Severity.INFO, Confidence.HIGH, title, explanation, List.of(), List.of(),
                "Capture the plan with EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON). ANALYZE executes the statement, so for "
                        + "INSERT, UPDATE or DELETE run it inside a transaction you roll back, on a non-production copy.",
                "The checks that did run are still valid for the data available."));
    }
}
