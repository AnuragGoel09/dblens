package dev.dblens.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.plan.SyntheticPlans;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Cases that are hard to reproduce with real data on demand (cold caches, very slow queries, Limit
 * nodes) using small hand-written plans in PostgreSQL's format.
 */
class PlanAnalyzerSyntheticTest {

    private final PlanParser parser = new PlanParser();
    private final PlanAnalyzer analyzer = new PlanAnalyzer();

    private List<Finding> findings(String json) {
        return analyzer.analyze(parser.parse(json)).findings();
    }

    private static List<String> ids(List<Finding> findings) {
        return findings.stream().map(Finding::ruleId).toList();
    }

    @Test
    void manyBlocksReadFromDiskAreReported() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"events\", \"Plan Rows\": 1000000,"
                + " \"Actual Rows\": 1000000, \"Actual Loops\": 1, \"Actual Total Time\": 900, \"Actual Startup Time\": 0,"
                + " \"Shared Hit Blocks\": 2000, \"Shared Read Blocks\": 150000}, \"Execution Time\": 950}]";
        Finding f = findings(json).stream().filter(x -> x.ruleId().equals("high-disk-reads")).findFirst().orElseThrow();
        assertEquals(Severity.WARNING, f.severity(), "150,000 blocks ≥ 10× the threshold");
        assertEquals(List.of("n0"), f.nodeIds());
        assertTrue(f.limitations().contains("operating system"));
    }

    @Test
    void warmCacheIsNotReportedAsDiskReads() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Shared Hit Blocks\": 150000, \"Shared Read Blocks\": 20}}]";
        assertFalse(ids(findings(json)).contains("high-disk-reads"));
    }

    @Test
    void slowAndVerySlowExecution() {
        assertEquals(Severity.WARNING, findings("[{\"Plan\": {\"Node Type\": \"Result\"}, \"Execution Time\": 2500}]").stream()
                .filter(f -> f.ruleId().equals("slow-execution")).findFirst().orElseThrow().severity());
        assertEquals(Severity.CRITICAL, findings("[{\"Plan\": {\"Node Type\": \"Result\"}, \"Execution Time\": 45000}]").get(0).severity());
        assertFalse(ids(findings("[{\"Plan\": {\"Node Type\": \"Result\"}, \"Execution Time\": 12}]")).contains("slow-execution"));
    }

    @Test
    void overestimateBelowLimitIsExpectedAndNotReported() {
        String json = "[{\"Plan\": {\"Node Type\": \"Limit\", \"Plan Rows\": 10, \"Actual Rows\": 10, \"Actual Loops\": 1,"
                + " \"Plans\": [{\"Node Type\": \"Seq Scan\", \"Relation Name\": \"t\", \"Plan Rows\": 500000,"
                + " \"Actual Rows\": 10, \"Actual Loops\": 1}]}}]";
        assertFalse(ids(findings(json)).contains("row-misestimate"));
    }

    @Test
    void misestimateIsReportedOnceWhereItOriginates() {
        // The scan underestimates; the join above inherits the same error and must not be reported again.
        String json = "[{\"Plan\": {\"Node Type\": \"Hash Join\", \"Plan Rows\": 50, \"Actual Rows\": 90000, \"Actual Loops\": 1,"
                + " \"Plans\": [{\"Node Type\": \"Seq Scan\", \"Relation Name\": \"a\", \"Plan Rows\": 50, \"Actual Rows\": 90000, \"Actual Loops\": 1},"
                + " {\"Node Type\": \"Hash\", \"Plan Rows\": 10, \"Actual Rows\": 10, \"Actual Loops\": 1}]}}]";
        List<Finding> misestimates = findings(json).stream().filter(f -> f.ruleId().equals("row-misestimate")).toList();
        assertEquals(1, misestimates.size());
        assertEquals(List.of("n1"), misestimates.get(0).nodeIds());
    }

    @Test
    void smallMisestimatesInAbsoluteTermsAreIgnored() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Plan Rows\": 1, \"Actual Rows\": 40, \"Actual Loops\": 1}}]";
        assertFalse(ids(findings(json)).contains("row-misestimate"), "40× but only 39 rows");
    }

    @Test
    void nestedLoopOverUnindexedInnerSeqScanIsAWarning() {
        Finding f = findings(SyntheticPlans.nestedLoopWithSeqScanInner()).stream()
                .filter(x -> x.ruleId().equals("nested-loop-repeated-inner")).findFirst().orElseThrow();
        assertEquals(Severity.WARNING, f.severity());
        assertTrue(f.suggestedInvestigation().contains("index"), f.suggestedInvestigation());
    }

    @Test
    void nestedLoopWithMisestimatedOuterPointsAtTheEstimate() {
        String json = "[{\"Plan\": {\"Node Type\": \"Nested Loop\", \"Actual Rows\": 5000, \"Actual Loops\": 1, \"Actual Total Time\": 100, \"Actual Startup Time\": 0,"
                + " \"Plans\": [{\"Node Type\": \"Seq Scan\", \"Relation Name\": \"a\", \"Plan Rows\": 3, \"Actual Rows\": 5000, \"Actual Loops\": 1, \"Actual Total Time\": 5, \"Actual Startup Time\": 0},"
                + " {\"Node Type\": \"Index Scan\", \"Relation Name\": \"b\", \"Index Name\": \"b_pkey\", \"Plan Rows\": 1, \"Actual Rows\": 1, \"Actual Loops\": 5000, \"Actual Total Time\": 0.018, \"Actual Startup Time\": 0}]},"
                + " \"Execution Time\": 101}]";
        Finding f = findings(json).stream().filter(x -> x.ruleId().equals("nested-loop-repeated-inner")).findFirst().orElseThrow();
        assertEquals(Severity.WARNING, f.severity());
        assertTrue(f.suggestedInvestigation().contains("expected about 3 outer rows"), f.suggestedInvestigation());
    }

    @Test
    void neverExecutedNodesAreIgnored() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Plan Rows\": 100000, \"Actual Rows\": 0, \"Actual Loops\": 0,"
                + " \"Actual Total Time\": 0, \"Actual Startup Time\": 0}}]";
        assertFalse(ids(findings(json)).contains("row-misestimate"));
    }

    @Test
    void nodeStatsAreNullWithoutTimings() {
        AnalysisResult r = analyzer.analyze(parser.parse("[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Actual Rows\": 5, \"Actual Loops\": 1}}]"));
        NodeStats s = r.nodeStats().get("n0");
        assertNull(s.inclusiveTimeMs());
        assertNull(s.selfTimeMs());
        assertNull(s.selfTimeShare());
        assertFalse(s.timingPrecise());
    }

    // ---- CTEs ----

    @Test
    void cteWhoseRowsAreMostlyDiscardedAfterwardsIsReported() {
        AnalysisResult r = analyzer.analyze(parser.parse(SyntheticPlans.cteReadOnce(100_000, 2_000, 50)));
        Finding f = r.findings().stream().filter(x -> x.ruleId().equals("cte-mostly-unused")).findFirst().orElseThrow();
        assertEquals(Severity.WARNING, f.severity(), "the CTE takes 90% of execution time");
        assertTrue(f.title().contains("100,000 rows"), f.title());
        assertTrue(f.title().contains("at most 50"), "bounded by the join's output, not the filter's 2,000");
        // The CTE Scan does not also carry the 900 ms of computing the CTE.
        assertEquals(80.0, r.nodeStats().get("n5").selfTimeMs(), 0.001);
        assertEquals(600.0, r.nodeStats().get("n1").selfTimeMs(), 0.001);
    }

    @Test
    void cteWhoseRowsAreMostlyUsedIsNotReported() {
        assertFalse(ids(findings(SyntheticPlans.cteReadOnce(100_000, 60_000, 60_000))).contains("cte-mostly-unused"));
    }

    @Test
    void smallCteIsNotReported() {
        assertFalse(ids(findings(SyntheticPlans.cteReadOnce(5_000, 10, 10))).contains("cte-mostly-unused"));
    }

    @Test
    void tinyTempWritesWithoutASpillMarkerAreNotReported() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"t\", \"Plan Rows\": 10,"
                + " \"Actual Rows\": 10, \"Actual Loops\": 1, \"Actual Total Time\": 5, \"Actual Startup Time\": 0,"
                + " \"Temp Written Blocks\": 1}, \"Execution Time\": 6}]";
        assertFalse(ids(findings(json)).contains("disk-spill"), "8 kB of temp files is noise");
    }
}
