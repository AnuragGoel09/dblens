package dev.dblens.comparison;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.NodeStats;
import dev.dblens.comparison.PlanComparison.ChangeKind;
import dev.dblens.comparison.PlanComparison.Direction;
import dev.dblens.comparison.PlanComparison.FindingChanges;
import dev.dblens.comparison.PlanComparison.FindingRef;
import dev.dblens.comparison.PlanComparison.Match;
import dev.dblens.comparison.PlanComparison.MetricChange;
import dev.dblens.comparison.PlanComparison.NodeChange;
import dev.dblens.comparison.PlanComparison.Verdict;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanMetrics;
import dev.dblens.plan.model.PlanNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Compares two analyzed plans. Deterministic and free of Spring, like the analyzer.
 *
 * <p>Operations are matched top-down: the two roots correspond, then each operation's inputs are aligned
 * by kind (a scan of the same table, any join, any aggregate, any sort, otherwise the same node type)
 * keeping their order. Scans of the same table left unmatched (for example after the tree was reshaped)
 * are paired in a second pass. So a Seq Scan on orders that became a Bitmap Heap Scan on orders is one
 * changed operation, and the new Bitmap Index Scan beneath it is an added one.
 */
public final class PlanComparer {

    /** Smaller relative changes in time are within normal run-to-run variation. */
    static final double TIME_NOISE = 0.10;
    /** Changes in cost, rows and buffers smaller than this are reported as unchanged. */
    static final double OTHER_NOISE = 0.02;
    /** An operation's own time must change by this share and by at least {@link #SELF_TIME_MIN_MS} to be noted. */
    static final double SELF_TIME_CHANGE = 0.25;
    static final double SELF_TIME_MIN_MS = 1.0;
    static final int MAX_NODE_CHANGES = 40;
    /** Smallest time change worth reporting, whatever the percentage. */
    static final double MIN_TIME_CHANGE_MS = 0.5;
    /** Smallest change in shared blocks worth reporting (about 400 kB). */
    static final double MIN_BLOCK_CHANGE = 50;

    /** The fixed metric labels shown in comparisons (fixed text, so never a leak of a plan's names). */
    public static final List<String> METRIC_LABELS = List.of("Execution time", "Planning time", "Total cost (planner estimate)",
            "Rows returned", "Shared blocks hit (cache)", "Shared blocks read", "Temp blocks written (disk spill)", "Operations");

    public PlanComparison compare(ParsedPlan before, AnalysisResult beforeAnalysis, ParsedPlan after, AnalysisResult afterAnalysis) {
        PlanMetrics b = PlanMetrics.of(before);
        PlanMetrics a = PlanMetrics.of(after);

        List<MetricChange> metrics = new ArrayList<>();
        MetricChange time = metric("executionTimeMs", "Execution time", "ms", b.executionTimeMs(), a.executionTimeMs(), TIME_NOISE, MIN_TIME_CHANGE_MS, true);
        metrics.add(time);
        metrics.add(metric("planningTimeMs", "Planning time", "ms", b.planningTimeMs(), a.planningTimeMs(), TIME_NOISE, MIN_TIME_CHANGE_MS, true));
        MetricChange cost = metric("totalCost", "Total cost (planner estimate)", "", b.totalCost(), a.totalCost(), OTHER_NOISE, 0, true);
        metrics.add(cost);
        metrics.add(metric("actualRows", "Rows returned", "rows", b.actualRows(), a.actualRows(), OTHER_NOISE, 0, null));
        metrics.add(metric("sharedHitBlocks", "Shared blocks hit (cache)", "blocks", d(b.sharedHitBlocks()), d(a.sharedHitBlocks()), OTHER_NOISE, MIN_BLOCK_CHANGE, true));
        metrics.add(metric("sharedReadBlocks", "Shared blocks read", "blocks", d(b.sharedReadBlocks()), d(a.sharedReadBlocks()), OTHER_NOISE, MIN_BLOCK_CHANGE, true));
        metrics.add(metric("tempWrittenBlocks", "Temp blocks written (disk spill)", "blocks", d(b.tempWrittenBlocks()), d(a.tempWrittenBlocks()), 0, 0, true));
        metrics.add(metric("operations", "Operations", "", (double) b.nodeCount(), (double) a.nodeCount(), 0, 0, null));

        Matcher matcher = new Matcher(before.root(), after.root());
        List<NodeChange> changes = nodeChanges(matcher, beforeAnalysis, afterAnalysis);
        List<Match> matches = new ArrayList<>();
        matcher.pairs.forEach((bn, an) -> matches.add(new Match(bn.id(), an.id())));

        FindingChanges findings = findingChanges(before.root(), beforeAnalysis, after.root(), afterAnalysis, matcher);

        Verdict verdict;
        String basis;
        String headline;
        if (time.direction() != Direction.UNAVAILABLE) {
            basis = "execution time";
            verdict = time.direction() == Direction.IMPROVED ? Verdict.FASTER
                    : time.direction() == Direction.REGRESSED ? Verdict.SLOWER : Verdict.SIMILAR;
            headline = headline(verdict, time, "ms");
        } else if (cost.direction() != Direction.UNAVAILABLE) {
            basis = "planner cost estimate (no measured times)";
            verdict = cost.direction() == Direction.IMPROVED ? Verdict.FASTER
                    : cost.direction() == Direction.REGRESSED ? Verdict.SLOWER : Verdict.SIMILAR;
            headline = headline(verdict, cost, "") + " by the planner's cost estimate";
        } else {
            basis = "none";
            verdict = Verdict.UNKNOWN;
            headline = "These plans have no times or costs to compare.";
        }

        return new PlanComparison(verdict, basis, headline, metrics, changes, matches, findings,
                warnings(before, after, b, a, time));
    }

    // ---- metrics ----

    /**
     * @param noise         relative change below which the metric counts as unchanged
     * @param minChange     absolute change below which the metric counts as unchanged
     * @param lowerIsBetter true for times, costs and I/O; null where a change is neither good nor bad
     */
    private static MetricChange metric(String key, String label, String unit, Double before, Double after, double noise,
                                       double minChange, Boolean lowerIsBetter) {
        if (before == null || after == null) {
            return new MetricChange(key, label, unit, before, after, null, null, Direction.UNAVAILABLE);
        }
        double change = after - before;
        Double pct = before == 0 ? null : round(change / before * 100, 1);
        boolean significant = change != 0 && Math.abs(change) >= minChange
                && (before == 0 || Math.abs(change / before) > noise);
        Direction dir = !significant ? Direction.UNCHANGED
                : lowerIsBetter == null ? Direction.CHANGED
                : (change < 0) == lowerIsBetter ? Direction.IMPROVED : Direction.REGRESSED;
        return new MetricChange(key, label, unit, before, after, round(change, 3), pct, dir);
    }

    private static String headline(Verdict verdict, MetricChange m, String unit) {
        String values = "(" + num(m.before()) + (unit.isEmpty() ? "" : " " + unit) + " → " + num(m.after())
                + (unit.isEmpty() ? "" : " " + unit) + ")";
        return switch (verdict) {
            case FASTER -> m.changePercent() != null
                    ? num(Math.abs(m.changePercent())) + "% faster " + values : "Faster " + values;
            case SLOWER -> m.changePercent() != null
                    ? num(Math.abs(m.changePercent())) + "% slower " + values : "Slower " + values;
            default -> "About the same " + values + ", within the run-to-run variation of a single measurement";
        };
    }

    // ---- warnings ----

    private static List<String> warnings(ParsedPlan before, ParsedPlan after, PlanMetrics b, PlanMetrics a, MetricChange time) {
        List<String> w = new ArrayList<>();
        Set<String> tb = tables(before.root());
        Set<String> ta = tables(after.root());
        if (!tb.equals(ta)) {
            w.add("The plans read different tables (" + String.join(", ", tb) + " vs " + String.join(", ", ta)
                    + "). They may be for different queries, so differences may not come from the change you made.");
        }
        if (before.capabilities().actuals() != after.capabilities().actuals()) {
            w.add("Only one plan was captured with ANALYZE, so measured times and rows can't be compared. "
                    + "Capture both with EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON).");
        } else if (before.capabilities().buffers() != after.capabilities().buffers()) {
            w.add("Only one plan was captured with BUFFERS, so I/O can't be compared.");
        }
        if (b.actualRows() != null && a.actualRows() != null && !Objects.equals(b.actualRows(), a.actualRows())) {
            w.add("The queries returned different numbers of rows (" + num(b.actualRows()) + " vs " + num(a.actualRows())
                    + "). Check that they are the same query on the same data.");
        }
        if (time.direction() != Direction.UNAVAILABLE) {
            w.add("Each plan is a single run. Times vary between runs and with caching, so repeat both a few times "
                    + "before relying on a small difference.");
        }
        if (b.sharedReadBlocks() != null && a.sharedReadBlocks() != null && b.sharedReadBlocks() > 0 && a.sharedReadBlocks() == 0) {
            w.add("The \"before\" plan read blocks from disk and the \"after\" plan read none: part of the speed-up may be "
                    + "a warmer cache rather than the change itself.");
        }
        return w;
    }

    private static Set<String> tables(PlanNode root) {
        Set<String> out = new TreeSet<>();
        root.walk(n -> {
            if (n.relationName() != null) {
                out.add(n.relationName());
            }
        });
        return out;
    }

    // ---- operations ----

    private List<NodeChange> nodeChanges(Matcher m, AnalysisResult ba, AnalysisResult aa) {
        List<NodeChange> out = new ArrayList<>();
        m.pairs.forEach((bn, an) -> {
            List<String> notes = notes(bn, an, ba.nodeStats().get(bn.id()), aa.nodeStats().get(an.id()));
            if (!notes.isEmpty()) {
                out.add(new NodeChange(ChangeKind.CHANGED, bn.id(), an.id(), label(an), an.relationName(), notes,
                        selfMs(ba, bn), selfMs(aa, an)));
            }
        });
        for (PlanNode n : m.unmatchedBefore()) {
            out.add(new NodeChange(ChangeKind.REMOVED, n.id(), null, label(n), n.relationName(), List.of(), selfMs(ba, n), null));
        }
        for (PlanNode n : m.unmatchedAfter()) {
            out.add(new NodeChange(ChangeKind.ADDED, null, n.id(), label(n), n.relationName(), List.of(), null, selfMs(aa, n)));
        }
        return out.size() > MAX_NODE_CHANGES ? out.subList(0, MAX_NODE_CHANGES) : out;
    }

    private static List<String> notes(PlanNode b, PlanNode a, NodeStats bs, NodeStats as) {
        List<String> notes = new ArrayList<>();
        if (!b.nodeType().equals(a.nodeType())) {
            notes.add(b.nodeType() + " → " + a.nodeType());
        }
        if (b.nodeType().equals(a.nodeType()) && !Objects.equals(b.indexName(), a.indexName())) {
            notes.add("index " + (b.indexName() == null ? "none" : b.indexName()) + " → " + (a.indexName() == null ? "none" : a.indexName()));
        }
        if (b.joinType() != null && a.joinType() != null && !b.joinType().equals(a.joinType())) {
            notes.add("join type " + b.joinType() + " → " + a.joinType());
        }
        if (b.strategy() != null && a.strategy() != null && !b.strategy().equals(a.strategy())) {
            notes.add("strategy " + b.strategy() + " → " + a.strategy());
        }
        detail(notes, b, a, "Sort Method");
        detail(notes, b, a, "Hash Batches");
        detail(notes, b, a, "Workers Launched");
        Long tb = b.buffers() == null ? null : b.buffers().tempWritten();
        Long ta = a.buffers() == null ? null : a.buffers().tempWritten();
        if (tb != null && ta != null && (tb == 0) != (ta == 0)) {
            notes.add(ta == 0 ? "no longer spills to disk (temp blocks written " + tb + " → 0)"
                    : "now spills to disk (temp blocks written 0 → " + ta + ")");
        }
        Long lb = b.actuals() == null ? null : b.actuals().loops();
        Long la = a.actuals() == null ? null : a.actuals().loops();
        if (lb != null && la != null && !lb.equals(la)) {
            notes.add("loops " + lb + " → " + la);
        }
        if (bs != null && as != null && bs.timingPrecise() && as.timingPrecise() && bs.selfTimeMs() != null && as.selfTimeMs() != null) {
            double diff = as.selfTimeMs() - bs.selfTimeMs();
            double base = Math.max(bs.selfTimeMs(), 0.001);
            if (Math.abs(diff) >= SELF_TIME_MIN_MS && Math.abs(diff) / base >= SELF_TIME_CHANGE) {
                notes.add("own time " + num(bs.selfTimeMs()) + " ms → " + num(as.selfTimeMs()) + " ms");
            }
        }
        return notes;
    }

    private static void detail(List<String> notes, PlanNode b, PlanNode a, String key) {
        Object vb = b.details().get(key);
        Object va = a.details().get(key);
        if (vb != null && va != null && !String.valueOf(vb).equals(String.valueOf(va))) {
            notes.add(key + " " + vb + " → " + va);
        }
    }

    private static Double selfMs(AnalysisResult analysis, PlanNode n) {
        NodeStats s = analysis.nodeStats().get(n.id());
        return s == null ? null : s.selfTimeMs();
    }

    /** "Seq Scan on orders", "Index Scan using idx on orders", "Hash Join". */
    static String label(PlanNode n) {
        StringBuilder sb = new StringBuilder(n.nodeType());
        if (n.indexName() != null) {
            sb.append(" using ").append(n.indexName());
        }
        if (n.relationName() != null) {
            sb.append(" on ").append(n.relationName());
        }
        return sb.toString();
    }

    // ---- findings ----

    private static FindingChanges findingChanges(PlanNode beforeRoot, AnalysisResult ba, PlanNode afterRoot,
                                                 AnalysisResult aa, Matcher m) {
        Map<String, PlanNode> beforeById = byId(beforeRoot);
        Map<String, PlanNode> afterById = byId(afterRoot);
        Map<String, String> beforeToAfter = new HashMap<>();
        m.pairs.forEach((bn, an) -> beforeToAfter.put(bn.id(), an.id()));

        List<FindingRef> resolved = new ArrayList<>();
        List<FindingRef> persisting = new ArrayList<>();
        Set<Finding> matchedAfter = new LinkedHashSet<>();
        for (Finding f : ba.findings()) {
            Finding same = null;
            for (Finding g : aa.findings()) {
                if (!matchedAfter.contains(g) && g.ruleId().equals(f.ruleId()) && sameSubject(f, g, beforeToAfter, beforeById, afterById)) {
                    same = g;
                    break;
                }
            }
            if (same == null) {
                resolved.add(ref(f));
            } else {
                matchedAfter.add(same);
                persisting.add(ref(same));
            }
        }
        List<FindingRef> introduced = aa.findings().stream().filter(g -> !matchedAfter.contains(g)).map(PlanComparer::ref).toList();
        return new FindingChanges(resolved, introduced, persisting);
    }

    /** Same operation (by the match), or the same table when the operation itself changed, or both plan-wide. */
    private static boolean sameSubject(Finding f, Finding g, Map<String, String> beforeToAfter, Map<String, PlanNode> beforeById,
                                       Map<String, PlanNode> afterById) {
        if (f.nodeIds().isEmpty() || g.nodeIds().isEmpty()) {
            return f.nodeIds().isEmpty() && g.nodeIds().isEmpty();
        }
        String mapped = beforeToAfter.get(f.nodeIds().get(0));
        if (mapped != null && g.nodeIds().contains(mapped)) {
            return true;
        }
        PlanNode bn = beforeById.get(f.nodeIds().get(0));
        PlanNode an = afterById.get(g.nodeIds().get(0));
        return bn != null && an != null && bn.relationName() != null && bn.relationName().equals(an.relationName());
    }

    private static FindingRef ref(Finding f) {
        return new FindingRef(f.ruleId(), f.severity().name(), f.title(), f.nodeIds().isEmpty() ? null : f.nodeIds().get(0));
    }

    private static Map<String, PlanNode> byId(PlanNode root) {
        Map<String, PlanNode> out = new HashMap<>();
        root.walk(n -> out.put(n.id(), n));
        return out;
    }

    // ---- matching ----

    /** Pairs operations of the two plans; see the class comment. */
    static final class Matcher {
        final Map<PlanNode, PlanNode> pairs = new LinkedHashMap<>();
        private final PlanNode beforeRoot;
        private final PlanNode afterRoot;

        Matcher(PlanNode beforeRoot, PlanNode afterRoot) {
            this.beforeRoot = beforeRoot;
            this.afterRoot = afterRoot;
            // The roots are aligned like any other inputs: paired only if they are the same kind of step.
            alignChildren(List.of(beforeRoot), List.of(afterRoot));
            pairLeftoverScans();
        }

        private void match(PlanNode b, PlanNode a) {
            pairs.put(b, a);
            alignChildren(b.children(), a.children());
        }

        /** Longest common subsequence of the two input lists by kind, then recurse into each pair. */
        private void alignChildren(List<PlanNode> bs, List<PlanNode> as) {
            int[][] lcs = new int[bs.size() + 1][as.size() + 1];
            for (int i = bs.size() - 1; i >= 0; i--) {
                for (int j = as.size() - 1; j >= 0; j--) {
                    lcs[i][j] = kind(bs.get(i)).equals(kind(as.get(j))) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
                }
            }
            int i = 0;
            int j = 0;
            while (i < bs.size() && j < as.size()) {
                if (kind(bs.get(i)).equals(kind(as.get(j)))) {
                    match(bs.get(i++), as.get(j++));
                } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                    i++;
                } else {
                    j++;
                }
            }
        }

        private void pairLeftoverScans() {
            List<PlanNode> before = unmatchedBefore();
            List<PlanNode> after = unmatchedAfter();
            for (PlanNode b : before) {
                if (b.relationName() == null || pairs.containsKey(b)) {
                    continue;
                }
                for (PlanNode a : after) {
                    // Same table is enough here, even if the plans alias it differently.
                    if (b.relationName().equals(a.relationName()) && !pairs.containsValue(a)) {
                        match(b, a);
                        break;
                    }
                }
            }
        }

        List<PlanNode> unmatchedBefore() {
            List<PlanNode> out = new ArrayList<>();
            beforeRoot.walk(n -> {
                if (!pairs.containsKey(n)) {
                    out.add(n);
                }
            });
            return out;
        }

        List<PlanNode> unmatchedAfter() {
            Set<PlanNode> used = new java.util.HashSet<>(pairs.values());
            List<PlanNode> out = new ArrayList<>();
            afterRoot.walk(n -> {
                if (!used.contains(n)) {
                    out.add(n);
                }
            });
            return out;
        }

        /** What makes two operations "the same step" of the query, whatever method each plan chose. */
        static String kind(PlanNode n) {
            if (n.relationName() != null) {
                return "scan:" + n.relationName() + ":" + Objects.requireNonNullElse(n.alias(), "");
            }
            return switch (n.nodeType()) {
                case "Nested Loop", "Hash Join", "Merge Join" -> "join";
                case "Aggregate", "GroupAggregate", "HashAggregate", "MixedAggregate" -> "aggregate";
                case "Sort", "Incremental Sort" -> "sort";
                case "Gather", "Gather Merge" -> "gather";
                default -> n.nodeType().toLowerCase(Locale.ROOT);
            };
        }
    }

    // ---- formatting ----

    private static Double d(Long v) {
        return v == null ? null : v.doubleValue();
    }

    private static double round(double v, int scale) {
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }

    /** Plain number: whole numbers without decimals, others with up to 3 decimals. */
    static String num(double v) {
        BigDecimal bd = BigDecimal.valueOf(v).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.scale() <= 0 ? bd.setScale(0, RoundingMode.UNNECESSARY).toPlainString() : bd.toPlainString();
    }
}
