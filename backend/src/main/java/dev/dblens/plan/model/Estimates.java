package dev.dblens.plan.model;

/**
 * Planner estimates for one node. These come from plain {@code EXPLAIN} and are present unless the
 * plan was captured with {@code COSTS OFF}. Each field is {@code null} when absent from the input.
 *
 * @param startupCost cost before the first row can be returned, in planner cost units
 * @param totalCost   cost to return all rows, in planner cost units
 * @param planRows    estimated rows returned per loop
 * @param planWidth   estimated average row width in bytes
 */
public record Estimates(Double startupCost, Double totalCost, Double planRows, Integer planWidth) {

    public static final Estimates NONE = new Estimates(null, null, null, null);

    public boolean hasNoValues() {
        return startupCost == null && totalCost == null && planRows == null && planWidth == null;
    }
}
