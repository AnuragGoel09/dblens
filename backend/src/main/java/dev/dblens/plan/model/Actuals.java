package dev.dblens.plan.model;

/**
 * Measured values for one node, present only when the plan was captured with {@code ANALYZE}.
 *
 * <p>PostgreSQL reports times and rows <em>per loop</em>: a node executed 49 times with
 * {@code rows = 10} returned 490 rows in total. Use {@link #totalRows()} and {@link #totalTimeMs()}
 * for the all-loops figures.
 *
 * <p>Times are {@code null} when the plan was captured with {@code TIMING OFF}; rows and loops are
 * still reported in that case. A node with {@code loops = 0} was never executed.
 *
 * @param startupTimeMs time to the first row, per loop, in milliseconds
 * @param totalTimeMs   time to return all rows, per loop, in milliseconds
 * @param rows          rows returned per loop (fractional on PostgreSQL 18+)
 * @param loops         number of times the node was executed
 */
public record Actuals(Double startupTimeMs, Double totalTimeMs, Double rows, Long loops) {

    public boolean neverExecuted() {
        return loops != null && loops == 0;
    }

    /** Rows returned across all loops, or {@code null} if rows or loops are unknown. */
    public Double totalRows() {
        return rows == null || loops == null ? null : rows * loops;
    }

    /** Time spent across all loops, or {@code null} if timing or loops are unknown. */
    public Double totalTimeAllLoopsMs() {
        return totalTimeMs == null || loops == null ? null : totalTimeMs * loops;
    }
}
