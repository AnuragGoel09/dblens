package dev.dblens.analysis;

import dev.dblens.plan.model.Actuals;
import dev.dblens.plan.model.Buffers;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** A parsed plan plus lookups and derived per-node values shared by all rules. */
public final class PlanContext {

    private final ParsedPlan plan;
    private final AnalyzerThresholds thresholds;
    private final List<PlanNode> nodes = new ArrayList<>();
    private final Map<String, PlanNode> parents = new HashMap<>();
    private final Map<String, NodeStats> stats = new LinkedHashMap<>();

    public PlanContext(ParsedPlan plan, AnalyzerThresholds thresholds) {
        this.plan = plan;
        this.thresholds = thresholds;
        index(plan.root(), null);
        Map<String, Double> inclusive = new HashMap<>();
        Map<String, Boolean> precise = new HashMap<>();
        computeInclusive(plan.root(), 1, inclusive, precise);
        Double denominator = plan.executionTimeMs() != null ? plan.executionTimeMs() : inclusive.get(plan.root().id());
        CteAttribution cte = attributeCtes(inclusive);
        for (PlanNode node : nodes) {
            stats.put(node.id(), stats(node, inclusive, precise, denominator, cte));
        }
    }

    /** The InitPlan node that computes the CTE with this name, or null. */
    public PlanNode cteDefinition(String cteName) {
        for (PlanNode node : nodes) {
            if ("InitPlan".equals(node.parentRelationship()) && ("CTE " + cteName).equals(node.subplanName())) {
                return node;
            }
        }
        return null;
    }

    /** The CTE Scan nodes that read the CTE with this name, in plan order. */
    public List<PlanNode> cteScans(String cteName) {
        return nodes.stream()
                .filter(n -> "CTE Scan".equals(n.nodeType()) && cteName.equals(n.details().get("CTE Name")))
                .toList();
    }

    /**
     * What to subtract from each CTE Scan so that it does not carry the cost of computing its CTE.
     *
     * <p>A CTE is computed lazily, by whichever CTE Scan reads a row first, so PostgreSQL reports the
     * CTE's work (its InitPlan's time and buffers) inside those scans as well as in the InitPlan. The
     * InitPlan is not subtracted from its parent (see {@link NodeStats}), so without this the work would
     * count twice: once in the InitPlan's own self time and again in the scan's. Each scan's numbers are
     * reduced by the CTE's, the slowest scan first, never below zero and never by more than the CTE
     * itself took in total.
     */
    private CteAttribution attributeCtes(Map<String, Double> inclusive) {
        CteAttribution out = new CteAttribution();
        for (PlanNode def : nodes) {
            String sub = def.subplanName();
            if (!"InitPlan".equals(def.parentRelationship()) || sub == null || !sub.startsWith("CTE ")) {
                continue;
            }
            List<PlanNode> scans = new ArrayList<>(cteScans(sub.substring(4)));
            scans.sort((a, b) -> Double.compare(inclusive.getOrDefault(b.id(), 0.0), inclusive.getOrDefault(a.id(), 0.0)));
            double remainingTime = inclusive.getOrDefault(def.id(), 0.0);
            long remainingRead = counter(def, Buffers::sharedRead);
            long remainingTemp = counter(def, Buffers::tempWritten);
            for (PlanNode scan : scans) {
                double t = Math.min(remainingTime, inclusive.getOrDefault(scan.id(), 0.0));
                long r = Math.min(remainingRead, counter(scan, Buffers::sharedRead));
                long w = Math.min(remainingTemp, counter(scan, Buffers::tempWritten));
                out.time.merge(scan.id(), t, Double::sum);
                out.sharedRead.merge(scan.id(), r, Long::sum);
                out.tempWritten.merge(scan.id(), w, Long::sum);
                remainingTime -= t;
                remainingRead -= r;
                remainingTemp -= w;
            }
        }
        return out;
    }

    private static long counter(PlanNode node, Function<Buffers, Long> counter) {
        Long v = node.buffers() == null ? null : counter.apply(node.buffers());
        return v == null ? 0 : v;
    }

    private static final class CteAttribution {
        final Map<String, Double> time = new HashMap<>();
        final Map<String, Long> sharedRead = new HashMap<>();
        final Map<String, Long> tempWritten = new HashMap<>();
    }

    public ParsedPlan plan() {
        return plan;
    }

    public AnalyzerThresholds thresholds() {
        return thresholds;
    }

    /** All nodes, depth first, parents before children. */
    public List<PlanNode> nodes() {
        return Collections.unmodifiableList(nodes);
    }

    public PlanNode parent(PlanNode node) {
        return parents.get(node.id());
    }

    public NodeStats stats(PlanNode node) {
        return stats.get(node.id());
    }

    public Map<String, NodeStats> allStats() {
        return Collections.unmodifiableMap(stats);
    }

    /** True if any ancestor has the given node type. */
    public boolean hasAncestor(PlanNode node, String nodeType) {
        for (PlanNode p = parent(node); p != null; p = parent(p)) {
            if (nodeType.equals(p.nodeType())) {
                return true;
            }
        }
        return false;
    }

    private void index(PlanNode node, PlanNode parent) {
        nodes.add(node);
        if (parent != null) {
            parents.put(node.id(), parent);
        }
        for (PlanNode child : node.children()) {
            index(child, node);
        }
    }

    /**
     * Inclusive time across loops. Below a Gather, loops count every process (leader and workers)
     * running concurrently, so loops are divided by the number of processes to approximate wall time.
     */
    private void computeInclusive(PlanNode node, int processes, Map<String, Double> out, Map<String, Boolean> precise) {
        Actuals a = node.actuals();
        if (a != null && a.totalTimeMs() != null && a.loops() != null) {
            double effectiveLoops = processes > 1 ? Math.max(1.0, (double) a.loops() / processes) : a.loops();
            double inclusive = a.loops() == 0 ? 0.0 : a.totalTimeMs() * effectiveLoops;
            out.put(node.id(), inclusive);
            // Per-loop times are printed with 3 decimals: up to ±0.0005 ms of rounding per loop.
            double roundingError = 0.0005 * effectiveLoops;
            precise.put(node.id(), roundingError <= 0.1 * Math.max(inclusive, 0.001) || effectiveLoops <= 1);
        }
        int childProcesses = processes;
        if (node.nodeType().startsWith("Gather")) {
            Object launched = node.details().get("Workers Launched");
            if (launched instanceof Number n) {
                childProcesses = n.intValue() + 1;
            }
        }
        for (PlanNode child : node.children()) {
            computeInclusive(child, childProcesses, out, precise);
        }
    }

    private static NodeStats stats(PlanNode node, Map<String, Double> inclusive, Map<String, Boolean> precise,
                                   Double denominator, CteAttribution cte) {
        Double incl = inclusive.get(node.id());
        Double self = null;
        boolean isPrecise = Boolean.TRUE.equals(precise.get(node.id()));
        if (incl != null) {
            double childSum = 0;
            boolean allKnown = true;
            for (PlanNode child : node.children()) {
                if ("InitPlan".equals(child.parentRelationship())) {
                    continue; // counted in the node that uses the InitPlan's result
                }
                Double c = inclusive.get(child.id());
                if (c == null) {
                    allKnown = false;
                } else {
                    childSum += c;
                    isPrecise &= Boolean.TRUE.equals(precise.get(child.id()));
                }
            }
            childSum += cte.time.getOrDefault(node.id(), 0.0);
            self = allKnown ? Math.max(0.0, incl - childSum) : null;
        }
        Double share = self != null && denominator != null && denominator > 0 ? Math.min(1.0, self / denominator) : null;
        return new NodeStats(node.id(), incl, self, share,
                selfBlocks(node, Buffers::sharedRead, cte.sharedRead.getOrDefault(node.id(), 0L)),
                selfBlocks(node, Buffers::tempWritten, cte.tempWritten.getOrDefault(node.id(), 0L)),
                incl != null && isPrecise);
    }

    /**
     * A buffer counter minus the same counter of all children (PostgreSQL counts are inclusive) and, for
     * a CTE Scan, minus the part that belongs to computing the CTE.
     */
    private static Long selfBlocks(PlanNode node, Function<Buffers, Long> counter, long cteShare) {
        if (node.buffers() == null || counter.apply(node.buffers()) == null) {
            return null;
        }
        long value = counter.apply(node.buffers()) - cteShare;
        for (PlanNode child : node.children()) {
            if (child.buffers() != null && counter.apply(child.buffers()) != null) {
                value -= counter.apply(child.buffers());
            }
        }
        return Math.max(0, value);
    }
}
