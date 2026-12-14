package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class ComparisonExplainerTest {

    private final ParsedPlan before = new PlanParser().parse(Fixtures.pair("add-index", "before"));
    private final ParsedPlan after = new PlanParser().parse(Fixtures.pair("add-index", "after"));
    private final AnalysisResult ba = new PlanAnalyzer().analyze(before);
    private final AnalysisResult aa = new PlanAnalyzer().analyze(after);
    private final ComparisonExplainer explainer = new ComparisonExplainer();

    @Test
    void contextHasPrefixedIdsConsistentPlaceholdersAndNoRealNames() {
        ExplanationService.Prompt p = explainer.prepare(before, ba, after, aa, "Why is orders faster?", true);
        String user = p.messages().get(1).content();
        assertTrue(user.contains("\"beforeId\":\"b1\""));
        assertTrue(user.contains("\"afterId\":\"a1\""));
        assertTrue(user.contains("Bitmap Heap Scan on table_1"));
        assertTrue(user.contains("Why is table_1 faster?"));
        assertTrue(user.contains("Bitmap Index Scan using index_"), "the new index is anonymized too");
        assertEquals(List.of(), LeakCheck.leaks(before.root(), p.messages()));
        assertEquals(List.of(), LeakCheck.leaks(after.root(), p.messages()));
        assertTrue(p.context().nodeIds().containsAll(List.of("b0", "b1", "a0", "a1", "a2")));
        assertFalse(p.context().nodeIds().contains("n1"));
    }

    @Test
    void answerIsCheckedAgainstBothPlansAndNamesAreRestored() {
        double beforeMs = before.executionTimeMs();
        double afterMs = after.executionTimeMs();
        String answer = "{\"summary\": \"The scan of table_1 now uses index_1.\", \"facts\": ["
                + "{\"text\": \"Execution time fell from " + beforeMs + " ms to " + afterMs + " ms.\", \"nodeIds\": [\"b0\", \"a0\"]},"
                + "{\"text\": \"b1 was a Seq Scan; a1 is a Bitmap Heap Scan.\", \"nodeIds\": [\"b1\", \"a1\", \"n1\"]},"
                + "{\"text\": \"It is now 98765 ms faster.\", \"nodeIds\": []}],"
                + "\"hypotheses\": [], \"nextSteps\": [\"Run both again a few times.\"]}";
        Explanation e = explainer.explain(before, ba, after, aa, null, true, new ScriptedProvider().answer(answer), "m");
        assertTrue(e.structured());
        assertEquals("The scan of orders now uses idx_orders_status.", e.summary());
        assertTrue(e.facts().get(0).verified());
        assertEquals(List.of("b0", "a0"), e.facts().get(0).nodeIds());
        assertEquals(List.of("n1"), e.verification().unknownNodeIds());
        assertFalse(e.facts().get(2).verified());
        assertEquals(List.of("98765 ms"), e.verification().unverifiedNumbers());
    }

    @Test
    void notAnonymizedWhenTheUserOptsOut() {
        ExplanationService.Prompt p = explainer.prepare(before, ba, after, aa, null, false);
        assertTrue(p.messages().get(1).content().contains("Bitmap Index Scan using idx_orders_status"));
    }
}
