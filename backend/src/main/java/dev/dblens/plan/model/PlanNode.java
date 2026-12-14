package dev.dblens.plan.model;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One operation in a PostgreSQL execution plan.
 *
 * <p>Any field may be {@code null} when the input does not contain it. DBLens never fills in a
 * missing value. Keys the parser does not map to a field (Filter, Sort Key, Hash Cond, Output,
 * Workers…) are kept verbatim in {@link #details()}, in input order.
 *
 * @param id                 stable id within the plan, in depth-first order ("n0" is the root)
 * @param depth              distance from the root (root is 0)
 * @param nodeType           e.g. "Seq Scan", "Hash Join"; always present
 * @param parentRelationship how this node feeds its parent: Outer, Inner, InitPlan, SubPlan…
 * @param subplanName        e.g. "InitPlan 1 (returns $0)" for subplans
 * @param estimates          planner estimates; never null, but its fields may be
 * @param actuals            measured values; null unless captured with ANALYZE
 * @param buffers            buffer usage; null unless captured with BUFFERS
 */
public record PlanNode(
        String id,
        int depth,
        String nodeType,
        String relationName,
        String schema,
        String alias,
        String indexName,
        String joinType,
        String strategy,
        String parentRelationship,
        String subplanName,
        Boolean parallelAware,
        Estimates estimates,
        Actuals actuals,
        Buffers buffers,
        Map<String, Object> details,
        List<PlanNode> children) {

    public PlanNode {
        details = details == null ? Map.of() : java.util.Collections.unmodifiableMap(details);
        children = children == null ? List.of() : List.copyOf(children);
        estimates = estimates == null ? Estimates.NONE : estimates;
    }

    /** Visits this node and all descendants, depth first, parents before children. */
    public void walk(Consumer<PlanNode> visitor) {
        visitor.accept(this);
        for (PlanNode child : children) {
            child.walk(visitor);
        }
    }
}
