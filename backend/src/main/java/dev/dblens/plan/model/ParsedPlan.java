package dev.dblens.plan.model;

import java.util.List;
import java.util.Map;

/**
 * A complete parsed plan: the node tree plus statement-level values.
 *
 * @param root             the top plan node
 * @param planningTimeMs   null unless captured with ANALYZE (or SUMMARY)
 * @param executionTimeMs  null unless captured with ANALYZE
 * @param planningBuffers  buffers used while planning; null unless BUFFERS (PostgreSQL 13+)
 * @param settings         non-default settings; empty unless captured with SETTINGS
 * @param triggers         trigger timings, kept verbatim
 * @param capabilities     which kinds of metric the input contains
 */
public record ParsedPlan(
        PlanNode root,
        Double planningTimeMs,
        Double executionTimeMs,
        Buffers planningBuffers,
        Map<String, String> settings,
        List<Map<String, Object>> triggers,
        Capabilities capabilities) {

    public ParsedPlan {
        settings = settings == null ? Map.of() : Map.copyOf(settings);
        triggers = triggers == null ? List.of() : List.copyOf(triggers);
    }

    /**
     * What the input contains, so the UI and analyzer can say "not available" instead of guessing.
     *
     * @param costs   any node has planner costs (false with COSTS OFF)
     * @param actuals any node has ANALYZE row counts
     * @param timing  any node has ANALYZE times (false with TIMING OFF)
     * @param buffers any node has BUFFERS counts
     */
    public record Capabilities(boolean costs, boolean actuals, boolean timing, boolean buffers) {}
}
