package dev.dblens.analysis;

/**
 * Values derived for one node, so rules and the UI agree on them.
 *
 * <p>PostgreSQL reports each node's time <em>including</em> its children, per loop. Inclusive time
 * here is the time across all loops (divided by the number of processes for nodes executed by
 * parallel workers, which run concurrently). Self time is inclusive time minus the children's
 * inclusive time, floored at zero. InitPlan children are not subtracted, because PostgreSQL counts
 * their time in whichever node uses their result. The one exception is a CTE: PostgreSQL counts the
 * work of computing it inside the CTE Scans that read it, so that work is subtracted from those scans
 * and left in the CTE's own InitPlan node. Self time is approximate for parallel plans and subplans.
 * Every field is null when the plan lacks the data to compute it.
 *
 * @param inclusiveTimeMs time spent in this node and its children
 * @param selfTimeMs      time spent in this node itself
 * @param selfTimeShare   self time as a fraction (0–1) of execution time
 * @param selfSharedRead  shared blocks read by this node itself (excluding children)
 * @param selfTempWritten temporary blocks written by this node itself
 * @param timingPrecise   false when PostgreSQL's rounding of per-loop times (to 0.001 ms) could
 *                        account for a large part of the derived times, e.g. tiny nodes run
 *                        thousands of times; time-based conclusions are then skipped
 */
public record NodeStats(
        String nodeId,
        Double inclusiveTimeMs,
        Double selfTimeMs,
        Double selfTimeShare,
        Long selfSharedRead,
        Long selfTempWritten,
        boolean timingPrecise) {}
