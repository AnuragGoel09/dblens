package dev.dblens.comparison;

import java.util.List;

/**
 * What changed between two plans of (presumably) the same query: plan-wide metrics, operations that
 * changed, appeared or disappeared, and findings resolved or introduced. Every value comes from the two
 * plans; nothing is estimated. Metrics missing from either plan are reported as unavailable.
 *
 * @param verdict  overall result, by execution time when both plans have it, else by planner cost
 * @param headline one sentence for the top of the page, built from the values below
 * @param matches  which operation in the "before" plan corresponds to which in the "after" plan
 * @param warnings reasons to be careful with the comparison (different capture options, different
 *                 tables, different result sizes, timing noise)
 */
public record PlanComparison(
        Verdict verdict,
        String verdictBasis,
        String headline,
        List<MetricChange> metrics,
        List<NodeChange> nodeChanges,
        List<Match> matches,
        FindingChanges findings,
        List<String> warnings) {

    public PlanComparison {
        metrics = List.copyOf(metrics);
        nodeChanges = List.copyOf(nodeChanges);
        matches = List.copyOf(matches);
        warnings = List.copyOf(warnings);
    }

    public enum Verdict { FASTER, SLOWER, SIMILAR, UNKNOWN }

    /** Whether a change is good, bad, too small to matter, or can't be judged. */
    public enum Direction { IMPROVED, REGRESSED, UNCHANGED, UNAVAILABLE, CHANGED }

    /**
     * One plan-wide metric in both plans.
     *
     * @param change        after minus before; null when either side is missing
     * @param changePercent relative change; null when either side is missing or before is zero
     */
    public record MetricChange(String key, String label, String unit, Double before, Double after, Double change,
                               Double changePercent, Direction direction) {}

    public enum ChangeKind { CHANGED, ADDED, REMOVED }

    /**
     * An operation that changed in a notable way, or exists in only one plan.
     *
     * @param notes what changed, e.g. "Seq Scan → Bitmap Heap Scan", "Hash Batches 1 → 16"
     */
    public record NodeChange(ChangeKind kind, String beforeId, String afterId, String label, String relation,
                             List<String> notes, Double beforeSelfMs, Double afterSelfMs) {

        public NodeChange {
            notes = List.copyOf(notes);
        }
    }

    public record Match(String beforeId, String afterId) {}

    /** A finding as shown in a comparison, with the operation it is about in its own plan. */
    public record FindingRef(String ruleId, String severity, String title, String nodeId) {}

    public record FindingChanges(List<FindingRef> resolved, List<FindingRef> introduced, List<FindingRef> persisting) {

        public FindingChanges {
            resolved = List.copyOf(resolved);
            introduced = List.copyOf(introduced);
            persisting = List.copyOf(persisting);
        }
    }
}
