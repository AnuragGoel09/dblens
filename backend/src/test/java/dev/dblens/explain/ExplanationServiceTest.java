package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.explain.llm.LlmProvider;
import dev.dblens.explain.llm.LlmRequest;
import dev.dblens.explain.llm.LlmResponse;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The full flow with a fake model, so prompts and verification are tested deterministically. */
class ExplanationServiceTest {

    private final ExplanationService service = new ExplanationService();
    private final ParsedPlan plan = new PlanParser().parse(Fixtures.plan("hash-join.json"));
    private final AnalysisResult analysis = new PlanAnalyzer().analyze(plan);

    /** Returns a canned answer and records what it was sent. */
    static final class FakeModel implements LlmProvider {
        final List<LlmRequest> requests = new ArrayList<>();
        final String answer;

        FakeModel(String answer) {
            this.answer = answer;
        }

        @Override
        public String name() {
            return "Fake";
        }

        @Override
        public LlmResponse complete(LlmRequest request) {
            requests.add(request);
            return new LlmResponse(answer, "fake-model-1");
        }

        @Override
        public List<String> listModels() {
            return List.of("fake-model-1");
        }
    }

    private String sentToModel(FakeModel model) {
        return model.requests.get(0).messages().get(1).content();
    }

    @Test
    void anonymizedPromptContainsNoRealNamesOrValues() {
        FakeModel model = new FakeModel("{\"summary\": \"ok\"}");
        service.explain(plan, analysis, new ExplanationRequest(ExplanationScope.plan(), "Why is orders slow?", true), model, "m");
        String prompt = sentToModel(model);
        for (String secret : List.of("orders", "customers", "customer_id", "status", "pending", "email")) {
            assertFalse(prompt.contains(secret), "leaked '" + secret + "'");
        }
        assertTrue(prompt.contains("table_1"));
        assertTrue(prompt.contains("\"executionTimeMs\""));
        assertTrue(prompt.contains("seq-scan-filter-discards-rows"));
        assertTrue(model.requests.get(0).jsonResponse());
        assertTrue(model.requests.get(0).messages().get(0).content().contains("Never invent or estimate metrics"));
    }

    @Test
    void notAnonymizedWhenTheUserOptsOut() {
        FakeModel model = new FakeModel("{\"summary\": \"ok\"}");
        Explanation e = service.explain(plan, analysis, new ExplanationRequest(ExplanationScope.plan(), null, false), model, "m");
        assertTrue(sentToModel(model).contains("orders"));
        assertFalse(e.anonymized());
    }

    @Test
    void restoresNamesAndVerifiesNumbersInTheAnswer() {
        double exec = plan.executionTimeMs();
        String answer = String.format(java.util.Locale.ROOT, """
                {"summary": "Most of the %.1f ms is the scan on table_1.",
                 "facts": [{"text": "The scan on table_1 reads 200,000 rows and discards 196,000.", "nodeIds": ["n1"]},
                           {"text": "The sort spills 512 MB to disk.", "nodeIds": ["n1", "n99"]}],
                 "hypotheses": [{"text": "col_3 may have few distinct values.", "nodeIds": ["n1"]}],
                 "nextSteps": ["Test CREATE INDEX ON table_1 (col_3) on a copy."]}""", exec);
        Explanation e = service.explain(plan, analysis, new ExplanationRequest(ExplanationScope.plan(), null, true),
                new FakeModel(answer), "m");

        assertTrue(e.structured());
        assertTrue(e.summary().contains("orders"), e.summary());
        assertEquals("The scan on orders reads 200,000 rows and discards 196,000.", e.facts().get(0).text());
        assertTrue(e.facts().get(0).verified());
        assertFalse(e.facts().get(1).verified(), "512 MB is not in the plan");
        assertEquals(List.of("512 MB"), e.facts().get(1).unverifiedNumbers());
        assertEquals(List.of("n1"), e.facts().get(1).nodeIds(), "unknown node ids are dropped");
        assertEquals(List.of("n99"), e.verification().unknownNodeIds());
        assertFalse(e.verification().allNumbersVerified());
        assertTrue(e.hypotheses().get(0).text().startsWith("status"), e.hypotheses().get(0).text());
        assertEquals("Test CREATE INDEX ON orders (status) on a copy.", e.nextSteps().get(0));
        assertEquals("Fake", e.provider());
        assertEquals("fake-model-1", e.model());
    }

    @Test
    void unstructuredAnswersAreShownButNeverMarkedVerified() {
        Explanation e = service.explain(plan, analysis, new ExplanationRequest(ExplanationScope.plan(), null, true),
                new FakeModel("The table_1 scan is slow."), "m");
        assertFalse(e.structured());
        assertEquals("The orders scan is slow.", e.summary());
        assertFalse(e.verification().allNumbersVerified());
    }

    @Test
    void nodeScopeIncludesTheNodeItsAncestorsAndChildrenOnly() {
        ExplanationService.Prompt p = service.prepare(plan, analysis, new ExplanationRequest(ExplanationScope.node("n2"), null, true));
        String prompt = p.messages().get(1).content();
        assertTrue(prompt.contains("Explain operation n2"));
        assertTrue(prompt.contains("\"id\":\"n0\"") && prompt.contains("\"id\":\"n2\"") && prompt.contains("\"id\":\"n3\""));
        assertFalse(prompt.contains("\"id\":\"n1\""), "sibling not needed");
    }

    @Test
    void findingScopeUsesThatFinding() {
        ExplanationService.Prompt p = service.prepare(plan, analysis, new ExplanationRequest(ExplanationScope.finding(0), null, true));
        assertTrue(p.messages().get(1).content().contains("\"rule\":\"seq-scan-filter-discards-rows\""));
        assertFalse(p.messages().get(1).content().contains("\"rule\":\"time-hotspot\""));
    }

    @Test
    void recommendationScopeAnonymizesTheIndexSqlAndName() {
        ExplanationService.Prompt p = service.prepare(plan, analysis,
                new ExplanationRequest(ExplanationScope.recommendation(0), null, true));
        String prompt = p.messages().get(1).content();
        assertTrue(prompt.contains("Explain the index recommendation"));
        assertTrue(prompt.contains("\"indexRecommendation\""));
        assertTrue(prompt.contains("CREATE INDEX CONCURRENTLY index_suggested ON table_1 (col_3);"), prompt);
        for (String secret : List.of("idx_orders_status", "orders", "status", "pending")) {
            assertFalse(prompt.contains(secret), "leaked '" + secret + "'");
        }
        assertTrue(prompt.contains("\"rule\":\"seq-scan-filter-discards-rows\""), "the finding behind it is included");
        assertTrue(prompt.contains("\"id\":\"n1\""), "the scan it would help is included");
    }

    @Test
    void recommendationScopeWithoutAnonymizationKeepsTheRealSql() {
        String prompt = service.prepare(plan, analysis, new ExplanationRequest(ExplanationScope.recommendation(0), null, false))
                .messages().get(1).content();
        assertTrue(prompt.contains("CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);"));
    }

    @Test
    void rejectsUnknownScopesAndOverlongQuestions() {
        assertThrows(IllegalArgumentException.class,
                () -> service.prepare(plan, analysis, new ExplanationRequest(ExplanationScope.recommendation(5), null, true)));
        assertThrows(IllegalArgumentException.class,
                () -> service.prepare(plan, analysis, new ExplanationRequest(ExplanationScope.node("n42"), null, true)));
        assertThrows(IllegalArgumentException.class,
                () -> service.prepare(plan, analysis, new ExplanationRequest(ExplanationScope.finding(9), null, true)));
        assertThrows(IllegalArgumentException.class,
                () -> new ExplanationRequest(ExplanationScope.plan(), "x".repeat(1001), true));
    }

    @Test
    void prepareAndFinishGiveTheSameResultAsExplain() {
        String answer = "{\"summary\": \"The scan on table_1 dominates.\", \"facts\": [{\"text\": \"It reads 200,000 rows.\", \"nodeIds\": [\"n1\"]}]}";
        ExplanationRequest request = new ExplanationRequest(ExplanationScope.plan(), null, true);
        Explanation direct = service.explain(plan, analysis, request, new FakeModel(answer), "m");
        ExplanationService.Prompt prompt = service.prepare(plan, analysis, request);
        Explanation viaBrowser = service.finish(prompt, answer, "Fake", "fake-model-1");
        assertEquals(direct, viaBrowser);
    }

    @Test
    void everyFixtureProducesAPromptWithoutRealNames() {
        for (String fixture : List.of("aggregate-subplans.json", "verbose-settings.json", "index-scan-filter.json",
                "nested-loop-many-loops.json", "sort-external-disk.json", "estimates-only.json")) {
            ParsedPlan p = new PlanParser().parse(Fixtures.plan(fixture));
            String prompt = service.prepare(p, new PlanAnalyzer().analyze(p),
                    new ExplanationRequest(ExplanationScope.plan(), null, true)).messages().get(1).content();
            for (String secret : List.of("orders", "customers", "customer_id", "dblens_fixture", "orders_pkey", "idx_orders", "pending")) {
                assertFalse(prompt.contains(secret), fixture + " leaked '" + secret + "'");
            }
        }
    }
}
