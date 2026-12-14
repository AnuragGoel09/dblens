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
}
