package dev.dblens.plan.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Parses real PostgreSQL 16 output. Timings change on every regeneration, so these tests assert on
 * plan structure, on which metrics exist, and on relationships between values, never on timings.
 */
class PlanParserFixtureTest {

    private final PlanParser parser = new PlanParser();

    private ParsedPlan parse(String fixture) {
        return parser.parse(Fixtures.plan(fixture));
    }

    @Test
    void seqScanWithFilterHasEstimatesActualsAndBuffers() {
        ParsedPlan plan = parse("seq-scan-filter.json");
        PlanNode root = plan.root();

        assertEquals("Seq Scan", root.nodeType());
        assertEquals("orders", root.relationName());
        assertEquals("n0", root.id());
        assertEquals(0, root.depth());
        assertTrue(root.children().isEmpty());

        assertNotNull(root.estimates().startupCost());
        assertTrue(root.estimates().totalCost() > root.estimates().startupCost());
        assertNotNull(root.estimates().planRows());
        assertNotNull(root.estimates().planWidth());

        assertNotNull(root.actuals());
        assertEquals(1L, root.actuals().loops());
        assertEquals(4000.0, root.actuals().rows(), "every 50th of 200,000 orders is pending");
        assertTrue(root.actuals().totalTimeMs() >= root.actuals().startupTimeMs());

        assertNotNull(root.buffers());
        assertTrue(root.buffers().sharedHit() + root.buffers().sharedRead() > 0);

        assertEquals("(status = 'pending'::text)", root.details().get("Filter"));
        assertTrue(root.details().containsKey("Rows Removed by Filter"));

        assertNotNull(plan.planningTimeMs());
        assertNotNull(plan.executionTimeMs());
        assertNotNull(plan.planningBuffers());
        assertEquals(new ParsedPlan.Capabilities(true, true, true, true), plan.capabilities());
    }

    @Test
    void indexScanRecordsIndexName() {
        PlanNode root = parse("index-scan.json").root();
        assertEquals("Index Scan", root.nodeType());
        assertEquals("orders_pkey", root.indexName());
        assertEquals("orders", root.relationName());
        assertEquals(1.0, root.actuals().rows());
        assertTrue(root.details().containsKey("Index Cond"));
    }

    @Test
    void indexOnlyScanKeepsHeapFetches() {
        PlanNode root = parse("index-only-scan.json").root();
        assertEquals("Index Only Scan", root.nodeType());
        assertEquals("orders_pkey", root.indexName());
        assertEquals(101.0, root.actuals().rows());
        assertTrue(root.details().containsKey("Heap Fetches"));
    }

    @Test
    void bitmapHeapScanHasBitmapIndexScanChild() {
        PlanNode root = parse("bitmap-heap-scan.json").root();
        assertEquals("Bitmap Heap Scan", root.nodeType());
        assertEquals(1, root.children().size());

        PlanNode child = root.children().get(0);
        assertEquals("Bitmap Index Scan", child.nodeType());
        assertEquals("idx_orders_customer_id", child.indexName());
        assertEquals("Outer", child.parentRelationship());
        assertEquals("n1", child.id());
        assertEquals(1, child.depth());
    }

    @Test
    void hashJoinTreeIsParsedInOrder() {
        PlanNode root = parse("hash-join.json").root();
        assertEquals("Hash Join", root.nodeType());
        assertEquals("Inner", root.joinType());
        assertEquals("(o.customer_id = c.id)", root.details().get("Hash Cond"));

        assertEquals(List.of("Hash Join", "Seq Scan", "Hash", "Seq Scan"), nodeTypes(root));
        assertEquals(List.of("n0", "n1", "n2", "n3"), ids(root));

        PlanNode outer = root.children().get(0);
        PlanNode hash = root.children().get(1);
        assertEquals("Outer", outer.parentRelationship());
        assertEquals("orders", outer.relationName());
        assertEquals("Inner", hash.parentRelationship());
        assertEquals("customers", hash.children().get(0).relationName());
        assertEquals(2, hash.children().get(0).depth());
    }

    @Test
    void nestedLoopReportsPerLoopValuesForInnerSide() {
        PlanNode root = parse("nested-loop.json").root();
        assertEquals("Nested Loop", root.nodeType());

        PlanNode outer = root.children().get(0);
        PlanNode inner = root.children().get(1);
        assertEquals("customers", outer.relationName());
        assertEquals(49.0, outer.actuals().rows(), "customers with id < 50");

        // The inner side runs once per outer row; PostgreSQL reports rows and times per loop.
        assertEquals(49L, inner.actuals().loops());
        assertEquals(inner.actuals().rows() * 49, inner.actuals().totalRows());
        assertEquals(root.actuals().rows(), inner.actuals().totalRows(), 0.0001,
                "every inner row joins to exactly one outer row");
    }

    @Test
    void mergeJoinHasOrderedInputs() {
        PlanNode root = parse("merge-join.json").root();
        assertEquals("Merge Join", root.nodeType());
        assertTrue(root.details().containsKey("Merge Cond"));
        assertEquals(200000.0, root.actuals().rows());
        assertEquals(2, root.children().size());
    }

    @Test
    void externalSortReportsDiskAndTempBlocks() {
        ParsedPlan plan = parse("sort-external-disk.json");
        PlanNode sort = plan.root();
        assertEquals("Sort", sort.nodeType());
        assertEquals("Disk", sort.details().get("Sort Space Type"));
        assertEquals("external merge", sort.details().get("Sort Method"));
        assertEquals(List.of("total DESC"), sort.details().get("Sort Key"));
        assertTrue(sort.buffers().usedTempFiles());
        assertTrue(sort.buffers().tempWritten() > 0);

        PlanNode scan = sort.children().get(0);
        assertFalse(scan.buffers().usedTempFiles(), "only the sort spills");
    }

    @Test
    void initPlansAreChildrenWithSubplanNames() {
        PlanNode root = parse("aggregate-subplans.json").root();
        assertEquals("Sort", root.nodeType());

        List<PlanNode> initPlans = root.children().stream()
                .filter(c -> "InitPlan".equals(c.parentRelationship()))
                .toList();
        assertEquals(2, initPlans.size());
        assertTrue(initPlans.get(0).subplanName().startsWith("InitPlan 1"));
        assertTrue(initPlans.get(1).subplanName().startsWith("InitPlan 2"));

        PlanNode aggregate = root.children().get(2);
        assertEquals("Aggregate", aggregate.nodeType());
        assertNotNull(aggregate.strategy());
        assertEquals(10, ids(root).size());
    }

    @Test
    void parallelWorkersShowAsLoops() {
        PlanNode root = parse("parallel-seq-scan.json").root();
        PlanNode gather = root.children().get(0);
        assertEquals("Gather", gather.nodeType());
        assertTrue(gather.details().containsKey("Workers Launched"));

        PlanNode scan = gather.children().get(0).children().get(0);
        assertEquals("Seq Scan", scan.nodeType());
        assertEquals(Boolean.TRUE, scan.parallelAware());
        assertEquals(3L, scan.actuals().loops(), "leader plus two workers");
    }

    @Test
    void estimatesOnlyPlanHasNoActualsBuffersOrTimings() {
        ParsedPlan plan = parse("estimates-only.json");
        assertEquals(new ParsedPlan.Capabilities(true, false, false, false), plan.capabilities());
        assertNull(plan.planningTimeMs());
        assertNull(plan.executionTimeMs());
        assertNull(plan.planningBuffers());
        plan.root().walk(n -> {
            assertNull(n.actuals(), "no ANALYZE: actuals must be absent, not zero");
            assertNull(n.buffers());
            assertNotNull(n.estimates().totalCost());
        });
    }

    @Test
    void analyzeWithoutBuffersHasActualsButNoBuffers() {
        ParsedPlan plan = parse("analyze-no-buffers.json");
        assertEquals(new ParsedPlan.Capabilities(true, true, true, false), plan.capabilities());
        assertNotNull(plan.executionTimeMs());
        plan.root().walk(n -> {
            assertNotNull(n.actuals());
            assertNull(n.buffers());
        });
    }

    @Test
    void verboseOutputAndSettingsArePreserved() {
        ParsedPlan plan = parse("verbose-settings.json");
        assertEquals("1MB", plan.settings().get("work_mem"));
        assertEquals("dblens_fixture", plan.settings().get("search_path"));

        PlanNode root = plan.root();
        assertEquals("Hashed", root.strategy());
        assertTrue(root.details().get("Output") instanceof List<?>);
        assertTrue(root.details().containsKey("Group Key"));
        assertEquals("dblens_fixture", root.children().get(0).schema());
        assertEquals("orders", root.children().get(0).alias());
    }

    @Test
    void rootBuffersIncludeChildren() {
        // PostgreSQL counts a child's buffers in its parent too; DBLens relies on this for totals.
        PlanNode root = parse("hash-join.json").root();
        root.walk(parent -> parent.children().forEach(child ->
                assertTrue(parent.buffers().sharedHit() >= child.buffers().sharedHit(),
                        parent.id() + " should include buffers of " + child.id())));
    }

    @Test
    void psqlAlignedOutputParsesLikeRawJson() {
        ParsedPlan plan = parser.parse(Fixtures.input("psql-aligned-output.txt"));
        assertEquals("Index Scan", plan.root().nodeType());
        assertEquals("orders_pkey", plan.root().indexName());
        assertNotNull(plan.executionTimeMs());
    }

    private static List<String> nodeTypes(PlanNode root) {
        List<String> out = new ArrayList<>();
        root.walk(n -> out.add(n.nodeType()));
        return out;
    }

    private static List<String> ids(PlanNode root) {
        List<String> out = new ArrayList<>();
        root.walk(n -> out.add(n.id()));
        return out;
    }
}
