package dev.dblens.recommendation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.SyntheticPlans;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class IndexAdvisorTest {

    private final PlanParser parser = new PlanParser();
    private final PlanAnalyzer analyzer = new PlanAnalyzer();
    private final IndexAdvisor advisor = new IndexAdvisor();

    private List<IndexRecommendation> recommend(String json) {
        ParsedPlan plan = parser.parse(json);
        AnalysisResult result = analyzer.analyze(plan);
        return advisor.recommend(plan, result.findings());
    }

    @Test
    void seqScanEqualityFilterGetsSingleColumnIndex() {
        List<IndexRecommendation> recs = recommend(Fixtures.plan("seq-scan-filter.json"));
        assertEquals(1, recs.size());
        IndexRecommendation r = recs.get(0);
        assertEquals("rec-1", r.id());
        assertEquals("orders", r.relation());
        assertEquals(List.of("status"), r.columns());
        assertEquals("CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);", r.sql());
        assertEquals(Confidence.MEDIUM, r.confidence());
        assertEquals(List.of("seq-scan-filter-discards-rows"), r.basedOn());
        assertEquals(List.of("n0"), r.nodeIds());
        assertTrue(r.tradeOffs().contains("INSERT, UPDATE and DELETE"));
        assertTrue(r.tradeOffs().contains("disk"));
        assertTrue(r.caveats().stream().anyMatch(c -> c.contains("existing indexes")));
        assertTrue(r.caveats().stream().anyMatch(c -> c.contains("partial index")));
    }

    @Test
    void indexScanFilterGetsCompositeIndexWithEqualityFirst() {
        IndexRecommendation r = recommend(Fixtures.plan("index-scan-filter.json")).get(0);
        assertEquals(List.of("status", "customer_id"), r.columns(), "equality column before the range column");
        assertEquals("CREATE INDEX CONCURRENTLY idx_orders_status_customer_id ON orders (status, customer_id);", r.sql());
        assertTrue(r.rationale().contains("idx_orders_customer_id"));
    }

    @Test
    void expressionInConditionMeansNoRecommendation() {
        // Filter is ((status = 'pending') AND ((id % 50) = 0)): an expression DBLens won't guess an index for.
        assertEquals(List.of(), recommend(Fixtures.plan("row-misestimate.json")));
    }

    @Test
    void plansWithoutWastefulScansGetNoRecommendations() {
        for (String fixture : List.of("index-scan.json", "nested-loop-many-loops.json", "sort-external-disk.json",
                "estimates-only.json", "merge-join.json")) {
            assertEquals(List.of(), recommend(Fixtures.plan(fixture)), fixture);
        }
    }

    @Test
    void unindexedNestedLoopInnerGetsJoinKeyIndexEvenWhenWrittenBackwards() {
        List<IndexRecommendation> recs = recommend(SyntheticPlans.nestedLoopWithSeqScanInner());
        // The same inner scan is flagged twice (filter discards rows, repeated inner side) but gets one index.
        assertEquals(1, recs.size());
        IndexRecommendation r = recs.get(0);
        assertEquals("orders", r.relation());
        assertEquals(List.of("customer_id"), r.columns(), "\"c.id = customer_id\" refers to orders.customer_id");
        assertEquals(java.util.Set.of("seq-scan-filter-discards-rows", "nested-loop-repeated-inner"),
                java.util.Set.copyOf(r.basedOn()));
    }

    @Test
    void orConditionsAreNotGuessedAt() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"t\", \"Actual Rows\": 10, \"Actual Loops\": 1,"
                + " \"Filter\": \"((a = 1) OR (b = 2))\", \"Rows Removed by Filter\": 99990}}]";
        assertEquals(List.of(), recommend(json));
    }

    @Test
    void schemaIsUsedWhenThePlanHasIt() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"orders\", \"Schema\": \"shop\","
                + " \"Alias\": \"orders\", \"Actual Rows\": 10, \"Actual Loops\": 1,"
                + " \"Filter\": \"((orders.status)::text = 'new'::text)\", \"Rows Removed by Filter\": 99990}}]";
        IndexRecommendation r = recommend(json).get(0);
        assertEquals(List.of("status"), r.columns(), "varchar cast is unwrapped");
        assertEquals("CREATE INDEX CONCURRENTLY idx_orders_status ON shop.orders (status);", r.sql());
    }

    @Test
    void rangeOnlyFilterHasLowConfidence() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"events\", \"Actual Rows\": 100, \"Actual Loops\": 1,"
                + " \"Filter\": \"(created_at > '2026-01-01 00:00:00+00'::timestamp with time zone)\", \"Rows Removed by Filter\": 99900}}]";
        IndexRecommendation r = recommend(json).get(0);
        assertEquals(List.of("created_at"), r.columns());
        assertEquals(Confidence.LOW, r.confidence());
        assertFalse(r.caveats().stream().anyMatch(c -> c.contains("partial index")));
    }

    @Test
    void generatedSqlIsOnlyEverCreateIndex() {
        for (String fixture : List.of("seq-scan-filter.json", "index-scan-filter.json", "hash-join.json")) {
            for (IndexRecommendation r : recommend(Fixtures.plan(fixture))) {
                assertTrue(r.sql().startsWith("CREATE INDEX CONCURRENTLY "), r.sql());
                assertTrue(r.sql().endsWith(");"), r.sql());
                assertEquals(1L, r.sql().chars().filter(c -> c == ';').count(), "a single statement");
            }
        }
    }
}
