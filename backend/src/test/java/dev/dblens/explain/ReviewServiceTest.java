package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.explain.Review.IndexOpinion;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReviewServiceTest {

    private final ParsedPlan plan = new PlanParser().parse(Fixtures.plan("hash-join.json"));
    private final AnalysisResult analysis = new PlanAnalyzer().analyze(plan); // 2 findings, 1 index recommendation
    private final ReviewService service = new ReviewService();

    private Review review(String answer, boolean anonymize) {
        return service.review(plan, analysis, anonymize, new ScriptedProvider().answer(answer), "m");
    }

    @Test
    void readsVerdictsAndIgnoresInvalidOrDuplicateEntries() {
        Review r = review("{\"summary\": \"The filter on table_1 matters most.\", \"findings\": ["
                + "{\"index\": 0, \"verdict\": \"Agree\", \"priority\": 1, \"reason\": \"It removes 196,000 rows.\"},"
                + "{\"index\": 1, \"verdict\": \"unsure\", \"priority\": 2, \"reason\": \"13.021 ms is already fast.\"},"
                + "{\"index\": 0, \"verdict\": \"disagree\", \"reason\": \"duplicate\"},"
                + "{\"index\": 7, \"verdict\": \"agree\", \"reason\": \"no such finding\"},"
                + "{\"index\": 1, \"verdict\": \"maybe\", \"reason\": \"bad verdict\"}],"
                + "\"indexes\": [{\"index\": 0, \"verdict\": \"keep\", \"reason\": \"col_3 is the filter column.\"}],"
                + "\"missed\": []}", true);

        assertTrue(r.structured());
        assertEquals("The filter on orders matters most.", r.summary());
        assertEquals(2, r.findings().size());
        assertEquals("agree", r.findings().get(0).verdict());
        assertEquals(1, r.findings().get(0).priority());
        assertTrue(r.findings().get(0).verified());
        assertEquals("unsure", r.findings().get(1).verdict());
        IndexOpinion keep = r.indexes().get(0);
        assertEquals("keep", keep.verdict());
        assertEquals("status is the filter column.", keep.reason());
        assertNull(keep.suggestion());
        assertTrue(r.verification().allNumbersVerified());
    }

    @Test
    void changedIndexWhoseColumnsThePlanShowsGetsSql() {
        Review r = review("{\"findings\": [], \"indexes\": [{\"index\": 0, \"verdict\": \"change\", \"reason\": \"Join key too.\","
                + " \"suggestion\": {\"table\": \"table_1\", \"columns\": [\"col_3\", \"col_1\"], \"include\": []}}]}", true);
        Review.Suggestion s = r.indexes().get(0).suggestion();
        assertTrue(s.checked());
        assertEquals("orders", s.table());
        assertEquals("CREATE INDEX CONCURRENTLY ON orders (status, customer_id);", s.sql());
    }

    @Test
    void changedIndexWithAColumnThePlanNeverShowsIsFlaggedAndHasNoSql() {
        Review r = review("{\"indexes\": [{\"index\": 0, \"verdict\": \"change\", \"reason\": \"Cover it.\","
                + " \"suggestion\": {\"table\": \"table_1\", \"columns\": [\"col_3\"], \"include\": [\"col_99\"]}}]}", true);
        Review.Suggestion s = r.indexes().get(0).suggestion();
        assertFalse(s.checked());
        assertNull(s.sql());
        assertEquals(ColumnCatalog.Status.ON_TABLE, s.columns().get(0).status());
        assertEquals(new ColumnCatalog.Column("col_99", ColumnCatalog.Status.NOT_IN_PLAN), s.include().get(0));
    }

    @Test
    void realNamesWhenNotAnonymized() {
        Review r = review("{\"indexes\": [{\"index\": 0, \"verdict\": \"change\", \"reason\": \"r\","
                + " \"suggestion\": {\"table\": \"orders\", \"columns\": [\"Status\"]}}]}", false);
        assertFalse(r.anonymized());
        assertEquals("CREATE INDEX CONCURRENTLY ON orders (status);", r.indexes().get(0).suggestion().sql());
    }

    @Test
    void missedProblemsKeepOnlyRealOperationsAndFlagNumbers() {
        Review r = review("{\"missed\": [{\"text\": \"n3 reads 20,000 rows; maybe 99999 pages.\", \"nodeIds\": [\"n3\", \"n77\"]}]}", true);
        assertEquals(List.of("n3"), r.missed().get(0).nodeIds());
        assertEquals(List.of("n77"), r.verification().unknownNodeIds());
        assertEquals(List.of("99999"), r.missed().get(0).unverifiedNumbers());
        assertFalse(r.verification().allNumbersVerified());
    }

    @Test
    void notJsonIsShownUnstructured() {
        Review r = review("Looks fine to me.", true);
        assertFalse(r.structured());
        assertEquals("Looks fine to me.", r.summary());
        assertTrue(r.findings().isEmpty());
    }

    @Test
    void promptCarriesAnonymizedRecommendationsAndLeaksNothing() {
        ReviewService.Prompt prompt = service.prepare(plan, analysis, true);
        String user = prompt.messages().get(1).content();
        assertTrue(user.contains("index_suggested ON table_1 (col_3)"));
        assertTrue(user.startsWith("Review DBLens's 2 findings and 1 index recommendations"));
        assertEquals(List.of(), LeakCheck.leaks(plan.root(), prompt.messages()));
    }

    @Test
    void quotesNamesPostgresWouldQuote() {
        assertEquals("orders", ReviewService.quote("orders"));
        assertEquals("\"Order Items\"", ReviewService.quote("Order Items"));
        assertEquals("\"say\"\"hi\"", ReviewService.quote("say\"hi"));
    }
}
