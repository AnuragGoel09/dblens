package dev.dblens.analysis;

import java.util.List;

/** One deterministic check. Implementations must only report what the plan shows. */
public interface AnalysisRule {

    /** Stable identifier used as {@link Finding#ruleId()}. */
    String id();

    List<Finding> evaluate(PlanContext context);
}
