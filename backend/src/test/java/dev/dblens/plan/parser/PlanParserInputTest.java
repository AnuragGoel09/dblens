package dev.dblens.plan.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.plan.parser.PlanParseException.Reason;
import org.junit.jupiter.api.Test;

/** Accepted input shapes, missing optional fields, and every rejection path. */
class PlanParserInputTest {

    private final PlanParser parser = new PlanParser();

    // ---- accepted shapes ----

    @Test
    void acceptsSingleStatementObjectWithoutArray() {
        ParsedPlan plan = parser.parse("{\"Plan\": {\"Node Type\": \"Result\"}, \"Execution Time\": 0.01}");
        assertEquals("Result", plan.root().nodeType());
        assertEquals(0.01, plan.executionTimeMs());
    }

    @Test
    void acceptsBarePlanNode() {
        ParsedPlan plan = parser.parse("{\"Node Type\": \"Seq Scan\", \"Relation Name\": \"t\", \"Total Cost\": 12.5}");
        assertEquals("Seq Scan", plan.root().nodeType());
        assertEquals(12.5, plan.root().estimates().totalCost());
        assertNull(plan.executionTimeMs());
    }

    @Test
    void acceptsJsonValueAndJsonStringFromApiClients() throws Exception {
        String raw = Fixtures.plan("index-scan.json");
        ParsedPlan fromTree = parser.parse(new ObjectMapper().readTree(raw));
        ParsedPlan fromText = parser.parse(TextNode.valueOf(raw));
        assertEquals(fromTree.root(), fromText.root());
    }

    @Test
    void ignoresByteOrderMarkAndSurroundingWhitespace() {
        ParsedPlan plan = parser.parse("﻿  \n[{\"Plan\": {\"Node Type\": \"Result\"}}]\n\n");
        assertEquals("Result", plan.root().nodeType());
    }

    // ---- missing optional fields are absent, never zero ----

    @Test
    void minimalNodeHasEveryOptionalFieldNull() {
        PlanNode node = parser.parse("[{\"Plan\": {\"Node Type\": \"Result\"}}]").root();
        assertTrue(node.estimates().hasNoValues());
        assertNull(node.actuals());
        assertNull(node.buffers());
        assertNull(node.relationName());
        assertNull(node.indexName());
        assertNull(node.joinType());
        assertTrue(node.children().isEmpty());
        assertTrue(node.details().isEmpty());
    }

    @Test
    void costsOffPlanHasNoCostsButKeepsActuals() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"t\","
                + " \"Actual Rows\": 5, \"Actual Loops\": 1}}]";
        ParsedPlan plan = parser.parse(json);
        assertEquals(new ParsedPlan.Capabilities(false, true, false, false), plan.capabilities());
        assertNull(plan.root().estimates().totalCost());
        assertNull(plan.root().actuals().totalTimeMs(), "TIMING OFF: no times, but rows are known");
        assertEquals(5.0, plan.root().actuals().totalRows());
    }

    @Test
    void neverExecutedNodeIsRecognised() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Actual Startup Time\": 0,"
                + " \"Actual Total Time\": 0, \"Actual Rows\": 0, \"Actual Loops\": 0}}]";
        assertTrue(parser.parse(json).root().actuals().neverExecuted());
    }

    @Test
    void partialBuffersKeepOnlyWhatIsPresent() {
        String json = "[{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Shared Hit Blocks\": 7}}]";
        PlanNode node = parser.parse(json).root();
        assertEquals(7L, node.buffers().sharedHit());
        assertNull(node.buffers().sharedRead());
        assertNull(node.buffers().tempWritten());
    }

    @Test
    void unknownKeysAreKeptInInputOrder() {
        String json = "[{\"Plan\": {\"Node Type\": \"Custom Scan\", \"Custom Plan Provider\": \"x\","
                + " \"Zeta\": 1, \"Alpha\": [1, 2]}}]";
        PlanNode node = parser.parse(json).root();
        assertEquals(java.util.List.of("Custom Plan Provider", "Zeta", "Alpha"),
                java.util.List.copyOf(node.details().keySet()));
    }

    @Test
    void fractionalActualRowsFromPostgres18AreAccepted() {
        String json = "[{\"Plan\": {\"Node Type\": \"Index Scan\", \"Actual Rows\": 0.5, \"Actual Loops\": 4}}]";
        assertEquals(2.0, parser.parse(json).root().actuals().totalRows());
    }

    // ---- rejections ----

    @Test
    void rejectsEmptyInput() {
        assertReason(Reason.EMPTY_INPUT, "   ");
        assertEquals(Reason.EMPTY_INPUT,
                assertThrows(PlanParseException.class, () -> parser.parse((String) null)).reason());
    }

    @Test
    void rejectsMalformedJsonWithLocation() {
        PlanParseException e = assertReason(Reason.MALFORMED_JSON, "[{\"Plan\": {\"Node Type\": \"Result\"}");
        assertTrue(e.getMessage().contains("line"), e.getMessage());
    }

    @Test
    void rejectsTrailingGarbage() {
        assertReason(Reason.MALFORMED_JSON, "[{\"Plan\": {\"Node Type\": \"Result\"}}] extra");
    }

    @Test
    void rejectsDuplicateKeys() {
        assertReason(Reason.MALFORMED_JSON, "[{\"Plan\": {\"Node Type\": \"A\", \"Node Type\": \"B\"}}]");
    }

    @Test
    void explainsTextFormatInput() {
        String text = "Seq Scan on orders  (cost=0.00..4334.00 rows=3900 width=14)\n"
                + "  Filter: (status = 'pending'::text)";
        PlanParseException e = assertReason(Reason.NOT_A_PLAN, text);
        assertTrue(e.getMessage().contains("FORMAT JSON"));
    }

    @Test
    void rejectsJsonThatIsNotAPlan() {
        assertReason(Reason.NOT_A_PLAN, "{\"hello\": \"world\"}");
        assertReason(Reason.NOT_A_PLAN, "[]");
        assertReason(Reason.NOT_A_PLAN, "[42]");
    }

    @Test
    void jsonStringIsUnwrappedOnceAndItsContentParsed() {
        // A JSON string is treated as pasted text (API clients send the raw textarea contents).
        assertEquals("Result", parser.parse("\"[{\\\"Plan\\\": {\\\"Node Type\\\": \\\"Result\\\"}}]\"").root().nodeType());
        assertReason(Reason.MALFORMED_JSON, "\"just a string\"");
    }

    @Test
    void rejectsMultiplePlans() {
        assertReason(Reason.MULTIPLE_PLANS,
                "[{\"Plan\": {\"Node Type\": \"Result\"}}, {\"Plan\": {\"Node Type\": \"Result\"}}]");
    }

    @Test
    void rejectsWrongFieldTypesWithPath() {
        PlanParseException e = assertReason(Reason.INVALID_FIELD,
                "[{\"Plan\": {\"Node Type\": \"Hash Join\", \"Plans\": [{\"Node Type\": \"Seq Scan\"},"
                        + " {\"Node Type\": \"Hash\", \"Total Cost\": \"cheap\"}]}}]");
        assertEquals("$[0].Plan.Plans[1]", e.path());
        assertTrue(e.getMessage().contains("Total Cost"));
    }

    @Test
    void rejectsMissingOrBlankNodeType() {
        assertReason(Reason.INVALID_FIELD, "[{\"Plan\": {\"Total Cost\": 1}}]");
        assertReason(Reason.INVALID_FIELD, "[{\"Plan\": {\"Node Type\": \" \"}}]");
    }

    @Test
    void rejectsNegativeAndNonIntegralCounts() {
        assertReason(Reason.INVALID_FIELD, "[{\"Plan\": {\"Node Type\": \"X\", \"Total Cost\": -1}}]");
        assertReason(Reason.INVALID_FIELD, "[{\"Plan\": {\"Node Type\": \"X\", \"Actual Loops\": 1.5}}]");
        assertReason(Reason.INVALID_FIELD, "[{\"Plan\": {\"Node Type\": \"X\", \"Plans\": {}}}]");
    }

    @Test
    void rejectsPlansOverTheNodeLimit() {
        PlanParser small = new PlanParser(new ParserLimits(3, 400, 1000, 1_000_000));
        String json = "[{\"Plan\": {\"Node Type\": \"A\", \"Plans\": [{\"Node Type\": \"B\"},"
                + " {\"Node Type\": \"C\"}, {\"Node Type\": \"D\"}]}}]";
        assertEquals(Reason.TOO_LARGE, assertThrows(PlanParseException.class, () -> small.parse(json)).reason());
    }

    @Test
    void rejectsDeeplyNestedInputSafely() {
        String deep = "[".repeat(5000) + "]".repeat(5000);
        assertReason(Reason.TOO_LARGE, deep);

        PlanParser shallow = new PlanParser(new ParserLimits(1000, 2, 1000, 1_000_000));
        assertEquals(Reason.TOO_LARGE, assertThrows(PlanParseException.class,
                () -> shallow.parse(chain(5))).reason());
    }

    @Test
    void rejectsInputOverTheCharacterLimit() {
        PlanParser tiny = new PlanParser(new ParserLimits(10, 10, 100, 20));
        assertEquals(Reason.TOO_LARGE, assertThrows(PlanParseException.class,
                () -> tiny.parse("[{\"Plan\": {\"Node Type\": \"Result\"}}]")).reason());
    }

    // ---- large plans ----

    @Test
    void parsesVeryLargePlansQuickly() {
        // 1 root with 5,000 children, each with one child: 10,001 nodes.
        StringBuilder sb = new StringBuilder("[{\"Plan\": {\"Node Type\": \"Append\", \"Total Cost\": 1, \"Plans\": [");
        for (int i = 0; i < 5000; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"Node Type\": \"Seq Scan\", \"Relation Name\": \"p").append(i)
                    .append("\", \"Actual Rows\": 1, \"Actual Loops\": 1, \"Plans\": [{\"Node Type\": \"Result\"}]}");
        }
        sb.append("]}}]");

        long start = System.nanoTime();
        ParsedPlan plan = parser.parse(sb.toString());
        long ms = (System.nanoTime() - start) / 1_000_000;

        int[] count = {0};
        plan.root().walk(n -> count[0]++);
        assertEquals(10_001, count[0]);
        assertEquals("n10000", lastId(plan.root()));
        assertTrue(ms < 5_000, "parsed in " + ms + " ms");
    }

    @Test
    void parsesDeepPlansWithinTheDepthLimit() {
        ParsedPlan plan = parser.parse(chain(300));
        PlanNode node = plan.root();
        while (!node.children().isEmpty()) {
            node = node.children().get(0);
        }
        assertEquals(300, node.depth());
        assertNotNull(node.nodeType());
    }

    private PlanParseException assertReason(Reason expected, String input) {
        PlanParseException e = assertThrows(PlanParseException.class, () -> parser.parse(input));
        assertEquals(expected, e.reason(), e.getMessage());
        return e;
    }

    /** A plan where each node has exactly one child, {@code depth} levels below the root. */
    private static String chain(int depth) {
        StringBuilder sb = new StringBuilder("[{\"Plan\": ");
        for (int i = 0; i < depth; i++) {
            sb.append("{\"Node Type\": \"Limit\", \"Plans\": [");
        }
        sb.append("{\"Node Type\": \"Result\"}");
        sb.append("]}".repeat(depth));
        sb.append("}]");
        return sb.toString();
    }

    private static String lastId(PlanNode root) {
        String[] last = {null};
        root.walk(n -> last[0] = n.id());
        return last[0];
    }
}
