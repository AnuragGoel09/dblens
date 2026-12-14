package dev.dblens.plan.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.plan.Fixtures;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlanMetricsTest {

    private final PlanParser parser = new PlanParser();

    @Test
    void fullPlanUsesRootTotalsAndStatementTimings() {
        ParsedPlan plan = parser.parse(Fixtures.plan("hash-join.json"));
        PlanMetrics m = PlanMetrics.of(plan);
        PlanNode root = plan.root();

        assertEquals(4, m.nodeCount());
        assertEquals(2, m.maxDepth());
        assertEquals(plan.executionTimeMs(), m.executionTimeMs());
        assertEquals(plan.planningTimeMs(), m.planningTimeMs());
        assertEquals(root.estimates().totalCost(), m.totalCost());
        assertEquals(root.estimates().planRows(), m.estimatedRows());
        assertEquals(4000.0, m.actualRows());
        assertEquals(root.buffers().sharedHit(), m.sharedHitBlocks());
        assertEquals(root.buffers().sharedRead(), m.sharedReadBlocks());
        assertEquals(List.of(), m.unavailable());
    }

    @Test
    void actualRowsMultiplyByLoops() {
        ParsedPlan plan = parser.parse("[{\"Plan\": {\"Node Type\": \"Result\", \"Actual Rows\": 3, \"Actual Loops\": 4}}]");
        assertEquals(12.0, PlanMetrics.of(plan).actualRows());
    }

    @Test
    void estimatesOnlyPlanListsWhatIsUnavailable() {
        PlanMetrics m = PlanMetrics.of(parser.parse(Fixtures.plan("estimates-only.json")));
        assertNull(m.executionTimeMs());
        assertNull(m.actualRows());
        assertNull(m.sharedHitBlocks());
        assertTrue(m.unavailable().containsAll(List.of(
                "planningTimeMs", "executionTimeMs", "actualRows", "sharedHitBlocks", "sharedReadBlocks")));
        assertTrue(!m.unavailable().contains("totalCost"));
    }

    @Test
    void externalSortReportsTempBlocks() {
        PlanMetrics m = PlanMetrics.of(parser.parse(Fixtures.plan("sort-external-disk.json")));
        assertTrue(m.tempWrittenBlocks() > 0);
        assertTrue(m.tempReadBlocks() > 0);
    }
}
