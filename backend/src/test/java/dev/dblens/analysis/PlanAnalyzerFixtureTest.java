package dev.dblens.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Each rule against the real PostgreSQL plan built to trigger it, plus plans where it must stay silent. */
class PlanAnalyzerFixtureTest {

    private final PlanParser parser = new PlanParser();
    private final PlanAnalyzer analyzer = new PlanAnalyzer();

    private AnalysisResult analyze(String fixture) {
        return analyzer.analyze(parser.parse(Fixtures.plan(fixture)));
    }

    private static List<String> ruleIds(AnalysisResult r) {
        return r.findings().stream().map(Finding::ruleId).toList();
    }

    private static Finding only(AnalysisResult r, String ruleId) {
        List<Finding> matches = r.findings().stream().filter(f -> f.ruleId().equals(ruleId)).toList();
        assertEquals(1, matches.size(), "expected exactly one " + ruleId + " in " + ruleIds(r));
        return matches.get(0);
    }

    private static Optional<Object> evidence(Finding f, String label) {
        return f.evidence().stream().filter(e -> e.label().equals(label)).map(Evidence::value).findFirst();
    }

    // ---- row misestimate ----

    @Test
    void rowMisestimateIsReportedWithEstimateAndActual() {
        Finding f = only(analyze("row-misestimate.json"), "row-misestimate");
        assertEquals(Severity.WARNING, f.severity());
        assertEquals(List.of("n0"), f.nodeIds());
        assertEquals(21.0, evidence(f, "Estimated rows (per loop)").orElseThrow());
        assertEquals(4000.0, evidence(f, "Actual rows (per loop)").orElseThrow());
        assertTrue(evidence(f, "Condition").orElseThrow().toString().contains("id % '50'::bigint"));
        assertTrue(f.explanation().contains("more than estimated"), f.explanation());
        assertTrue(f.suggestedInvestigation().contains("ANALYZE"));
        assertTrue(f.suggestedInvestigation().contains("CREATE STATISTICS"));
        assertFalse(f.limitations().isBlank());
    }

    @Test
    void accurateEstimatesProduceNoMisestimate() {
        for (String fixture : List.of("hash-join.json", "nested-loop-many-loops.json", "merge-join.json", "index-scan.json")) {
            assertFalse(ruleIds(analyze(fixture)).contains("row-misestimate"), fixture);
        }
    }

    // ---- filters ----

    @Test
    void seqScanDiscardingMostRowsIsReported() {
        Finding f = only(analyze("seq-scan-filter.json"), "seq-scan-filter-discards-rows");
        assertEquals(Severity.WARNING, f.severity(), "200,000 rows scanned");
        assertEquals(Confidence.MEDIUM, f.confidence());
        assertEquals(200000L, evidence(f, "Rows read").orElseThrow());
        assertEquals(196000L, evidence(f, "Rows removed by filter").orElseThrow());
        assertEquals(4000L, evidence(f, "Rows returned").orElseThrow());
        assertTrue(f.title().contains("orders"));
        assertTrue(f.limitations().contains("often the right plan"), "a seq scan is not automatically a problem");
        assertTrue(f.limitations().contains("cannot see the table size"));
    }

    @Test
    void indexScanWithInefficientFilterIsReported() {
        Finding f = only(analyze("index-scan-filter.json"), "index-scan-filter-discards-rows");
        assertTrue(f.title().contains("idx_orders_customer_id"));
        assertEquals("((customer_id >= 1) AND (customer_id <= 4000))", evidence(f, "Index condition").orElseThrow());
        assertEquals(39200L, evidence(f, "Rows removed by filter").orElseThrow());
    }

    @Test
    void scansWithoutWastefulFiltersAreNotReported() {
        for (String fixture : List.of("index-scan.json", "index-only-scan.json", "bitmap-heap-scan.json", "merge-join.json")) {
            List<String> ids = ruleIds(analyze(fixture));
            assertFalse(ids.contains("seq-scan-filter-discards-rows"), fixture);
            assertFalse(ids.contains("index-scan-filter-discards-rows"), fixture);
        }
    }

    // ---- repeated execution ----

    @Test
    void nestedLoopWithManyInnerLoopsIsReported() {
        Finding f = only(analyze("nested-loop-many-loops.json"), "nested-loop-repeated-inner");
        assertEquals(List.of("n0", "n2"), f.nodeIds());
        assertEquals(4999L, evidence(f, "Inner side executions (loops)").orElseThrow());
        // Estimate was accurate and the inner side is an index scan: a deliberate, usually fine choice.
        assertEquals(Severity.INFO, f.severity());
        assertTrue(f.suggestedInvestigation().contains("deliberate choice"), f.suggestedInvestigation());
    }

    @Test
    void nestedLoopWithFewLoopsIsNotReported() {
        assertFalse(ruleIds(analyze("nested-loop.json")).contains("nested-loop-repeated-inner"), "only 49 loops");
    }

    @Test
    void correlatedSubqueryIsReported() {
        Finding f = only(analyze("correlated-subplan.json"), "subplan-per-row");
        assertEquals(1999L, evidence(f, "Executions (loops)").orElseThrow());
        assertTrue(evidence(f, "Subplan").orElseThrow().toString().startsWith("SubPlan 1"));
        assertTrue(f.suggestedInvestigation().contains("JOIN"));
    }

    // ---- disk spills ----

    @Test
    void externalSortIsReported() {
        Finding f = only(analyze("sort-external-disk.json"), "disk-spill");
        assertEquals(Severity.WARNING, f.severity());
        assertEquals(Confidence.HIGH, f.confidence());
        assertEquals("external merge", evidence(f, "Sort method").orElseThrow());
        assertTrue(f.suggestedInvestigation().contains("work_mem"));
        assertTrue(f.limitations().contains("per connection"));
    }

    @Test
    void hashBatchesAreReportedOnceOnTheHashNode() {
        Finding f = only(analyze("hash-batches-spill.json"), "disk-spill");
        assertEquals(List.of("n2"), f.nodeIds(), "attributed to the Hash, not repeated on the Hash Join");
        assertEquals(16L, evidence(f, "Hash batches").orElseThrow());
    }

    @Test
    void hashAggregateSpillIsReported() {
        Finding f = only(analyze("verbose-settings.json"), "disk-spill");
        assertEquals(List.of("n0"), f.nodeIds());
        assertTrue(f.explanation().contains("hash aggregate"), f.explanation());
    }

    @Test
    void inMemoryOperationsAreNotReportedAsSpills() {
        for (String fixture : List.of("hash-join.json", "aggregate-subplans.json", "merge-join.json")) {
            assertFalse(ruleIds(analyze(fixture)).contains("disk-spill"), fixture);
        }
    }

    // ---- time ----

    @Test
    void hotspotReportsSelfTimeShare() {
        AnalysisResult r = analyze("hash-join.json");
        Finding f = only(r, "time-hotspot");
        assertEquals(List.of("n1"), f.nodeIds(), "the Seq Scan on orders");
        NodeStats s = r.nodeStats().get("n1");
        assertTrue(s.selfTimeShare() > 0.4);
        assertTrue(s.timingPrecise());
    }

    @Test
    void imprecisePerLoopTimingsDoNotProduceHotspots() {
        // 1,999 loops of ~0.001 ms: PostgreSQL's rounding is as large as the values themselves.
        AnalysisResult r = analyze("correlated-subplan.json");
        assertFalse(ruleIds(r).contains("time-hotspot"));
        assertFalse(r.nodeStats().get("n2").timingPrecise());
    }

    @Test
    void initPlanTimeIsNotSubtractedFromItsParent() {
        AnalysisResult r = analyze("aggregate-subplans.json");
        NodeStats sort = r.nodeStats().get("n0");
        assertNotNull(sort.selfTimeMs());
        assertTrue(sort.selfTimeMs() >= 0);
        // Without the InitPlan rule the Sort's children would sum to more than the Sort and self time would be 0.
        ParsedPlan plan = parser.parse(Fixtures.plan("aggregate-subplans.json"));
        double nonInitChildren = plan.root().children().stream()
                .filter(c -> !"InitPlan".equals(c.parentRelationship()))
                .mapToDouble(c -> c.actuals().totalTimeMs()).sum();
        assertEquals(plan.root().actuals().totalTimeMs() - nonInitChildren, sort.selfTimeMs(), 0.0001);
    }

    @Test
    void parallelWorkerTimeIsNotMultipliedByWorkers() {
        AnalysisResult r = analyze("parallel-seq-scan.json");
        ParsedPlan plan = parser.parse(Fixtures.plan("parallel-seq-scan.json"));
        NodeStats scan = r.nodeStats().get("n3");
        assertTrue(scan.inclusiveTimeMs() <= plan.executionTimeMs(),
                "3 loops run concurrently; inclusive time must not exceed wall time");
    }

    // ---- input coverage ----

    @Test
    void estimatesOnlyPlanSaysWhatIsMissingAndNothingElse() {
        AnalysisResult r = analyze("estimates-only.json");
        assertEquals(List.of("limited-input"), ruleIds(r));
        assertTrue(r.findings().get(0).title().contains("Estimates only"));
    }

    @Test
    void planWithoutBuffersSaysSo() {
        assertTrue(only(analyze("analyze-no-buffers.json"), "limited-input").title().contains("BUFFERS"));
    }

    @Test
    void cleanFastPlansHaveNoFindings() {
        for (String fixture : List.of("index-scan.json", "index-only-scan.json", "bitmap-heap-scan.json")) {
            assertEquals(List.of(), ruleIds(analyze(fixture)), fixture);
        }
    }

    // ---- every finding is complete ----

    @Test
    void everyFindingOnEveryFixtureHasAllRequiredParts() {
        for (String fixture : List.of("aggregate-subplans.json", "analyze-no-buffers.json", "bitmap-heap-scan.json",
                "correlated-subplan.json", "estimates-only.json", "hash-batches-spill.json", "hash-join.json",
                "index-only-scan.json", "index-scan-filter.json", "index-scan.json", "merge-join.json",
                "nested-loop-many-loops.json", "nested-loop.json", "parallel-seq-scan.json", "row-misestimate.json",
                "seq-scan-filter.json", "sort-external-disk.json", "verbose-settings.json")) {
            AnalysisResult r = analyze(fixture);
            Severity previous = Severity.CRITICAL;
            for (Finding f : r.findings()) {
                assertNotNull(f.severity(), fixture);
                assertNotNull(f.confidence(), fixture);
                assertFalse(f.title().isBlank(), fixture);
                assertFalse(f.explanation().isBlank(), fixture);
                assertFalse(f.suggestedInvestigation().isBlank(), fixture);
                assertFalse(f.limitations().isBlank(), fixture);
                for (String id : f.nodeIds()) {
                    assertTrue(r.nodeStats().containsKey(id), fixture + ": unknown node " + id);
                }
                assertTrue(f.severity().compareTo(previous) <= 0, fixture + ": findings must be sorted by severity");
                previous = f.severity();
            }
        }
    }
}
