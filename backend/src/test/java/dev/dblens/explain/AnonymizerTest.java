package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.plan.parser.PlanParser;
import org.junit.jupiter.api.Test;

class AnonymizerTest {

    private final PlanParser parser = new PlanParser();

    private Anonymizer forFixture(String name) {
        return Anonymizer.forPlan(parser.parse(Fixtures.plan(name)).root());
    }

    @Test
    void replacesTablesAliasesColumnsAndLiteralsInConditions() {
        Anonymizer a = forFixture("hash-join.json");
        assertEquals("table_1", a.relation("orders"));
        assertEquals("table_2", a.relation("customers"));
        assertEquals("alias_1", a.alias("o"));
        assertEquals("(alias_1.col_1 = alias_2.col_2)", a.condition("(o.customer_id = c.id)"));
        assertEquals("(col_3 = 'value_1'::text)", a.condition("(status = 'pending'::text)"));
    }

    @Test
    void isDeterministicForTheSamePlan() {
        assertEquals(forFixture("hash-join.json").condition("(status = 'pending'::text)"),
                forFixture("hash-join.json").condition("(status = 'pending'::text)"));
    }

    @Test
    void keepsTypesFunctionsKeywordsAndNumbers() {
        Anonymizer a = forFixture("row-misestimate.json");
        String out = a.condition("((status = 'pending'::text) AND ((id % '50'::bigint) = 0))");
        assertTrue(out.contains("::text") && out.contains("::bigint") && out.contains(" AND ") && out.contains("= 0"), out);
        assertFalse(out.contains("status") || out.contains("pending") || out.contains("id %"), out);
    }

    @Test
    void handlesMultiWordTypesAndQuotedIdentifiers() {
        PlanNode root = parser.parse("[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"Events\","
                + " \"Filter\": \"((\\\"CreatedAt\\\" > '2026-01-01 00:00:00+00'::timestamp with time zone) AND (kind = ANY ('{a,b}'::text[])))\"}}]").root();
        Anonymizer a = Anonymizer.forPlan(root);
        String out = a.condition((String) root.details().get("Filter"));
        assertTrue(out.contains("::timestamp with time zone"), out);
        assertTrue(out.contains("::text[]"), out);
        assertTrue(out.contains("ANY ("), out);
        assertFalse(out.contains("CreatedAt") || out.contains("2026-01-01") || out.contains("kind"), out);
    }

    @Test
    void freeTextOnlyReplacesKnownNamesAndExactConditions() {
        Anonymizer a = forFixture("seq-scan-filter.json");
        String title = "Sequential scan on orders reads 200,000 rows; the total time is high. Filter: (status = 'pending'::text)";
        String out = a.text(title);
        assertTrue(out.contains("table_1"), out);
        assertTrue(out.contains("the total time is high"), "English words are not treated as columns: " + out);
        assertTrue(out.contains("(col_1 = 'value_1'::text)") || out.contains("(col_2 = 'value_1'::text)"), out);
        assertFalse(out.contains("orders") || out.contains("pending"), out);
    }

    @Test
    void restoresNamesInTheModelsAnswer() {
        Anonymizer a = forFixture("hash-join.json");
        String answer = "The scan on table_1 (alias alias_1) filters col_3 = 'value_1'; index_9 is unknown.";
        assertEquals("The scan on orders (alias o) filters status = 'pending'; index_9 is unknown.", a.restore(answer));
    }

    @Test
    void restoresCapitalisedPlaceholders() {
        // Real answer from openai/gpt-oss-120b: "Table_1 likely lacks an index on status".
        Anonymizer a = forFixture("hash-join.json");
        assertEquals("orders likely lacks an index; customers is small.", a.restore("Table_1 likely lacks an index; TABLE_2 is small."));
    }

    @Test
    void anonymizesSchemasIndexesAndCteNames() {
        Anonymizer a = forFixture("verbose-settings.json");
        assertEquals("schema_1", a.schema("dblens_fixture"));
        Anonymizer b = forFixture("index-scan.json");
        assertEquals("index_1", b.index("orders_pkey"));
        assertEquals("orders_pkey", b.restore("index_1"));
    }

    @Test
    void disabledAnonymizerChangesNothing() {
        Anonymizer off = Anonymizer.disabled();
        assertEquals("orders", off.relation("orders"));
        assertEquals("(status = 'pending'::text)", off.condition("(status = 'pending'::text)"));
        assertEquals("table_1", off.restore("table_1"));
        assertFalse(off.enabled());
    }
}
