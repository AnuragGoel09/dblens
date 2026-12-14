package dev.dblens.comparison;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.comparison.PlanComparison.ChangeKind;
import dev.dblens.comparison.PlanComparison.Direction;
import dev.dblens.comparison.PlanComparison.MetricChange;
import dev.dblens.comparison.PlanComparison.NodeChange;
import dev.dblens.comparison.PlanComparison.Verdict;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Real before/after pairs from fixtures/pairs. Timings differ per generation, so assertions are on structure. */
class PlanComparerTest {

    private final PlanParser parser = new PlanParser();
    private final PlanAnalyzer analyzer = new PlanAnalyzer();

    private PlanComparison compare(String before, String after) {
        ParsedPlan b = parser.parse(before);
        ParsedPlan a = parser.parse(after);
        return new PlanComparer().compare(b, analyzer.analyze(b), a, analyzer.analyze(a));
    }

    private PlanComparison pair(String name) {
        return compare(Fixtures.pair(name, "before"), Fixtures.pair(name, "after"));
    }

    private static MetricChange metric(PlanComparison c, String key) {
        return c.metrics().stream().filter(m -> m.key().equals(key)).findFirst().orElseThrow();
    }

    private static NodeChange change(PlanComparison c, ChangeKind kind, String label) {
        return c.nodeChanges().stream().filter(n -> n.kind() == kind && n.label().equals(label)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + kind + " " + label + " in " + c.nodeChanges()));
    }

    @Test
    void addingTheRecommendedIndexChangesTheScanAndResolvesItsFindings() {
        PlanComparison c = pair("add-index");
        assertEquals(Verdict.FASTER, c.verdict());
        assertEquals("execution time", c.verdictBasis());
        assertTrue(c.headline().matches("\\d+(\\.\\d)?% faster \\(.* ms → .* ms\\)"), c.headline());
        NodeChange scan = change(c, ChangeKind.CHANGED, "Bitmap Heap Scan on orders");
        assertTrue(scan.notes().contains("Seq Scan → Bitmap Heap Scan"), scan.notes().toString());
        change(c, ChangeKind.ADDED, "Bitmap Index Scan using idx_orders_status");
        assertTrue(c.findings().resolved().stream().anyMatch(f -> f.ruleId().equals("seq-scan-filter-discards-rows")));
        assertTrue(c.findings().introduced().isEmpty());
        assertTrue(c.warnings().stream().noneMatch(w -> w.contains("different tables")));
        assertEquals(Direction.UNCHANGED, metric(c, "actualRows").direction());
    }

    @Test
    void moreWorkMemKeepsTheSortInMemory() {
        PlanComparison c = pair("more-work-mem");
        NodeChange sort = change(c, ChangeKind.CHANGED, "Sort");
        assertTrue(sort.notes().contains("Sort Method external merge → quicksort"), sort.notes().toString());
        assertTrue(sort.notes().stream().anyMatch(n -> n.startsWith("no longer spills to disk")));
        assertEquals(Direction.IMPROVED, metric(c, "tempWrittenBlocks").direction());
        assertEquals(0.0, metric(c, "tempWrittenBlocks").after());
        assertTrue(c.findings().resolved().stream().anyMatch(f -> f.ruleId().equals("disk-spill")));
    }

    @Test
    void lessWorkMemIsARegressionThatSpills() {
        PlanComparison c = pair("less-work-mem");
        NodeChange hash = change(c, ChangeKind.CHANGED, "Hash");
        assertTrue(hash.notes().stream().anyMatch(n -> n.startsWith("Hash Batches 1 → ")), hash.notes().toString());
        assertTrue(hash.notes().stream().anyMatch(n -> n.startsWith("now spills to disk")));
        assertEquals(Direction.REGRESSED, metric(c, "tempWrittenBlocks").direction());
        assertEquals(Direction.REGRESSED, metric(c, "totalCost").direction());
        assertTrue(c.findings().introduced().stream().anyMatch(f -> f.ruleId().equals("disk-spill")));
    }

    @Test
    void aPlanComparedWithItselfHasNoChanges() {
        String plan = Fixtures.plan("hash-join.json");
        PlanComparison c = compare(plan, plan);
        assertEquals(Verdict.SIMILAR, c.verdict());
        assertTrue(c.headline().startsWith("About the same"));
        assertEquals(List.of(), c.nodeChanges());
        assertEquals(4, c.matches().size());
        assertEquals(2, c.findings().persisting().size());
        assertTrue(c.findings().resolved().isEmpty() && c.findings().introduced().isEmpty());
    }

    @Test
    void joinStrategyChangeIsOneChangedOperation() {
        PlanComparison c = compare(Fixtures.plan("hash-join.json"), Fixtures.plan("nested-loop.json"));
        assertTrue(change(c, ChangeKind.CHANGED, "Nested Loop").notes().contains("Hash Join → Nested Loop"));
        change(c, ChangeKind.REMOVED, "Hash");
        assertTrue(c.warnings().stream().anyMatch(w -> w.contains("different numbers of rows (4000 vs 490)")));
    }

    @Test
    void differentQueriesAndCaptureOptionsAreFlaggedAndMissingMetricsAreUnavailable() {
        PlanComparison c = compare(Fixtures.plan("seq-scan-filter.json"), Fixtures.plan("estimates-only.json"));
        assertTrue(c.warnings().stream().anyMatch(w -> w.contains("read different tables")));
        assertTrue(c.warnings().stream().anyMatch(w -> w.contains("Only one plan was captured with ANALYZE")));
        MetricChange time = metric(c, "executionTimeMs");
        assertEquals(Direction.UNAVAILABLE, time.direction());
        assertNull(time.after(), "missing, never zero");
        assertNull(time.change());
        assertEquals("planner cost estimate (no measured times)", c.verdictBasis());
        assertTrue(c.headline().endsWith("by the planner's cost estimate"));
        assertTrue(c.nodeChanges().stream().noneMatch(n -> n.label().equals("Seq Scan on orders")),
                "the orders scan is matched even though the plans alias it differently");
    }

    @Test
    void tinyChangesAreNotReportedAsRegressions() {
        PlanComparison c = pair("add-index");
        // planning time moves by a fraction of a millisecond and a handful of blocks are read: noise
        assertEquals(Direction.UNCHANGED, metric(c, "planningTimeMs").direction());
        assertEquals(Direction.UNCHANGED, metric(c, "sharedReadBlocks").direction());
    }

    @Test
    void formatsNumbersPlainly() {
        assertEquals("4000", PlanComparer.num(4000.0));
        assertEquals("15.655", PlanComparer.num(15.6549));
        assertEquals("0.5", PlanComparer.num(0.5));
    }
}
