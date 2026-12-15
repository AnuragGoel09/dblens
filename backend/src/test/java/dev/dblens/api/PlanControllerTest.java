package dev.dblens.api;

import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.dblens.config.DbLensProperties;
import dev.dblens.config.PlanParserConfig;
import dev.dblens.config.WebConfig;
import dev.dblens.plan.Fixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(PlanController.class)
@Import({GlobalExceptionHandler.class, WebConfig.class, PlanParserConfig.class})
@EnableConfigurationProperties(DbLensProperties.class)
class PlanControllerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void analyzesPlanSentAsJson() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.set("plan", objectMapper.readTree(Fixtures.plan("hash-join.json")));

        analyze(body.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisId").isString())
                .andExpect(jsonPath("$.summary.nodeCount").value(4))
                .andExpect(jsonPath("$.summary.rootNodeType").value("Hash Join"))
                .andExpect(jsonPath("$.summary.capabilities.buffers").value(true))
                .andExpect(jsonPath("$.metrics.executionTimeMs").isNumber())
                .andExpect(jsonPath("$.metrics.actualRows").value(4000.0))
                .andExpect(jsonPath("$.plan.nodeType").value("Hash Join"))
                .andExpect(jsonPath("$.plan.details['Hash Cond']").value("(o.customer_id = c.id)"))
                .andExpect(jsonPath("$.plan.children[1].children[0].relationName").value("customers"))
                .andExpect(jsonPath("$.nodeStats.n1.selfTimeMs").isNumber())
                .andExpect(jsonPath("$.nodeStats.n1.timingPrecise").value(true))
                .andExpect(jsonPath("$.findings[0].ruleId").value("seq-scan-filter-discards-rows"))
                .andExpect(jsonPath("$.findings[0].severity").value("WARNING"))
                .andExpect(jsonPath("$.findings[0].nodeIds[0]").value("n1"))
                .andExpect(jsonPath("$.findings[0].evidence[?(@.label == 'Rows removed by filter')].value").value(196000))
                .andExpect(jsonPath("$.findings[0].limitations").isString())
                .andExpect(jsonPath("$.recommendations[0].sql")
                        .value("CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);"))
                .andExpect(jsonPath("$.recommendations[0].tradeOffs").isString());
    }

    @Test
    void analyzesRawPastedTextIncludingPsqlOutput() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("plan", Fixtures.input("psql-aligned-output.txt"));

        analyze(body.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plan.nodeType").value("Index Scan"))
                .andExpect(jsonPath("$.plan.indexName").value("orders_pkey"));
    }

    @Test
    void omitsMetricsThatTheInputDoesNotContain() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("plan", Fixtures.plan("estimates-only.json"));

        analyze(body.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics.totalCost").isNumber())
                .andExpect(jsonPath("$.metrics.executionTimeMs").doesNotExist())
                .andExpect(jsonPath("$.metrics.actualRows").doesNotExist())
                .andExpect(jsonPath("$.plan.actuals").doesNotExist())
                .andExpect(jsonPath("$.summary.unavailableMetrics", hasItems("executionTimeMs", "actualRows")))
                .andExpect(jsonPath("$.findings[0].ruleId").value("limited-input"))
                .andExpect(jsonPath("$.recommendations").isEmpty());
    }

    @Test
    void unreadablePlanReturns422WithReason() throws Exception {
        analyze("{\"plan\": \"Seq Scan on orders  (cost=0.00..4334.00 rows=3900 width=14)\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNPARSEABLE_PLAN"))
                .andExpect(jsonPath("$.reason").value("NOT_A_PLAN"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void invalidFieldReportsPath() throws Exception {
        analyze("{\"plan\": [{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Total Cost\": \"high\"}}]}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("INVALID_FIELD"))
                .andExpect(jsonPath("$.path").value("$[0].Plan"));
    }

    @Test
    void missingPlanIsAValidationError() throws Exception {
        analyze("{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("plan"));
    }

    @Test
    void malformedRequestBodyIsRejected() throws Exception {
        analyze("{\"plan\": ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_JSON"));
    }

    private ResultActions analyze(String body) throws Exception {
        return mvc.perform(post("/api/v1/plans/analyze")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    // ---- PR 6: comparison ----

    private ResultActions compare(String body) throws Exception {
        return mvc.perform(post("/api/v1/plans/compare").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void comparesTwoPlansOfTheSameQuery() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("before", Fixtures.pair("add-index", "before"));
        body.put("after", Fixtures.pair("add-index", "after"));
        compare(body.toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.before.plan.children[0].nodeType").value("Seq Scan"))
                .andExpect(jsonPath("$.after.plan.children[0].nodeType").value("Bitmap Heap Scan"))
                .andExpect(jsonPath("$.comparison.verdict").value("FASTER"))
                .andExpect(jsonPath("$.comparison.metrics[0].key").value("executionTimeMs"))
                .andExpect(jsonPath("$.comparison.nodeChanges[0].notes[0]").value("Seq Scan → Bitmap Heap Scan"))
                .andExpect(jsonPath("$.comparison.matches[?(@.beforeId == 'n1')].afterId").value("n1"))
                .andExpect(jsonPath("$.comparison.findings.resolved[0].ruleId").value("seq-scan-filter-discards-rows"));
    }

    @Test
    void anUnreadablePlanInAComparisonSaysWhichSide() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("before", Fixtures.plan("hash-join.json"));
        body.put("after", "Seq Scan on orders (cost=0.00..1.00 rows=1 width=4)");
        compare(body.toString())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("UNPARSEABLE_PLAN"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("The \"after\" plan: ")));
    }

    @Test
    void comparisonNeedsBothPlans() throws Exception {
        compare("{\"before\": []}").andExpect(status().isBadRequest());
    }

    // ---- PR 7: export ----

    @Test
    void reportReturnsMarkdown() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("plan", Fixtures.plan("hash-join.json"));
        body.put("title", "pending orders");
        mvc.perform(post("/api/v1/plans/report").contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/markdown"))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("## pending orders\n")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("CREATE INDEX CONCURRENTLY idx_orders_status ON orders (status);")));
    }

    @Test
    void anonymizedReportHidesNames() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("plan", Fixtures.plan("hash-join.json"));
        body.put("anonymize", true);
        mvc.perform(post("/api/v1/plans/report").contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("ON table_1 (col_3)")))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("orders"))));
    }

    @Test
    void comparisonReportReturnsMarkdown() throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("before", Fixtures.pair("add-index", "before"));
        body.put("after", Fixtures.pair("add-index", "after"));
        mvc.perform(post("/api/v1/plans/compare/report").contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/markdown"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("- **Added:** Bitmap Index Scan using idx_orders_status")));
    }
}
