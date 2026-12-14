package dev.dblens.analysis;

import java.util.List;

/**
 * One evidence-backed observation about a plan.
 *
 * @param ruleId                 stable identifier of the rule, e.g. "row-misestimate"
 * @param nodeIds                plan nodes the finding is about (empty for plan-wide findings)
 * @param evidence               values from the plan that support it
 * @param suggestedInvestigation what to look at or try next
 * @param limitations            when the finding may not apply, and what DBLens cannot see
 */
public record Finding(
        String ruleId,
        Severity severity,
        Confidence confidence,
        String title,
        String explanation,
        List<String> nodeIds,
        List<Evidence> evidence,
        String suggestedInvestigation,
        String limitations) {

    public Finding {
        nodeIds = List.copyOf(nodeIds);
        evidence = List.copyOf(evidence);
    }
}
