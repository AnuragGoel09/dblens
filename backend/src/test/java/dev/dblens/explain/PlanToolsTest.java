package dev.dblens.explain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.plan.Fixtures;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import org.junit.jupiter.api.Test;

class PlanToolsTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final ParsedPlan plan = new PlanParser().parse(Fixtures.plan("hash-join.json"));
    private final AnalysisResult analysis = new PlanAnalyzer().analyze(plan);
    private final PlanTools tools = new PlanTools(plan, analysis, Anonymizer.forPlan(plan.root()));

    private JsonNode call(String name, String args) throws Exception {
        return mapper.readTree(tools.call(name, args));
    }

    @Test
    void overviewListsEveryOperationOfASmallPlanWithFindingsAndRecommendations() {
        JsonNode o = tools.overview();
        assertEquals(4, o.path("nodes").size());
        assertEquals("every operation, in plan order", o.path("operations").asText());
        assertEquals(2, o.path("findings").size());
        assertEquals("table_1", o.path("indexRecommendations").path(0).path("table").asText());
        assertEquals("col_3", o.path("indexRecommendations").path(0).path("columns").path(0).asText());
        assertFalse(o.toString().contains("orders"));
        assertFalse(o.path("nodes").path(0).has("rowMisestimateFactor"), "only shown when estimates are clearly off");
    }

    @Test
    void getNodeReturnsAnonymizedMeasuredDetails() throws Exception {
        JsonNode n = call("get_node", "{\"nodeId\":\"n1\"}");
        assertEquals("table_1", n.path("relation").asText());
        assertEquals("(col_3 = 'value_1'::text)", n.path("details").path("Filter").asText());
        assertEquals(196000L, n.path("details").path("Rows Removed by Filter").asLong());
        assertEquals("[0,1]", n.path("findingIndexes").toString());
        assertEquals("n0", n.path("parentId").asText());
        assertFalse(n.toString().contains("pending"));
    }

    @Test
    void badInputGivesAnErrorTheModelCanRecoverFrom() throws Exception {
        assertTrue(call("get_node", "{\"nodeId\":\"n42\"}").path("error").asText().contains("n42"));
        assertTrue(call("get_node", "not json").has("error"));
        assertTrue(call("get_node", "[1,2]").has("error"));
        assertTrue(call("find_nodes", "{}").has("error"));
        assertTrue(call("top_nodes", "{\"by\":\"vibes\"}").has("error"));
        assertTrue(call("get_finding", "{\"index\":9}").has("error"));
        assertTrue(call("drop_table", "{}").has("error"));
    }

    @Test
    void findNodesByTypeAndTable() throws Exception {
        assertEquals(2, call("find_nodes", "{\"type\":\"seq scan\"}").path("matches").asInt());
        JsonNode customers = call("find_nodes", "{\"table\":\"TABLE_2\"}");
        assertEquals(1, customers.path("matches").asInt());
        assertEquals("n3", customers.path("nodes").path(0).path("id").asText());
    }

    @Test
    void topNodesRanksBySelfTime() throws Exception {
        JsonNode top = call("top_nodes", "{\"by\":\"self_time\",\"limit\":2}");
        assertEquals("n1", top.path("nodes").path(0).path("id").asText());
        assertEquals(2, top.path("nodes").size());
        assertEquals(4, call("top_nodes", "{\"by\":\"cost\",\"limit\":999}").path("nodes").size(), "capped, never more than exist");
    }

    @Test
    void remembersNumbersFromLookupsForVerification() throws Exception {
        tools.overview();
        assertFalse(tools.numbersSeen().contains(1688.0));
        call("get_node", "{\"nodeId\":\"n1\"}");
        assertTrue(tools.numbersSeen().contains(1688.0), "shared hit blocks of n1");
    }

    @Test
    void findingAndRecommendationLookupsAreAnonymized() throws Exception {
        JsonNode f = call("get_finding", "{\"index\":0}");
        assertTrue(f.path("title").asText().contains("table_1"));
        assertTrue(f.has("suggestedInvestigation"));
        JsonNode r = call("get_index_recommendations", "{}");
        assertTrue(r.path("recommendations").path(0).path("sql").asText().contains("index_suggested ON table_1 (col_3)"));
        assertFalse(r.toString().contains("status"));
    }

    @Test
    void describesLookupsWithRealNames() {
        assertEquals("Searched operations orders", tools.describe("find_nodes", "{\"table\":\"table_1\"}"));
        assertEquals("Looked at operation n1", tools.describe("get_node", "{\"nodeId\":\"n1\"}"));
        assertEquals("Read index recommendations", tools.describe("get_index_recommendations", "{}"));
    }
}
