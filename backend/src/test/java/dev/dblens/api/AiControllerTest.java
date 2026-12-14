package dev.dblens.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.dblens.config.AiConfig;
import dev.dblens.config.AiProperties;
import dev.dblens.config.DbLensProperties;
import dev.dblens.config.PlanParserConfig;
import dev.dblens.config.WebConfig;
import dev.dblens.explain.llm.LlmException;
import dev.dblens.explain.llm.LlmProvider;
import dev.dblens.explain.llm.LlmRequest;
import dev.dblens.explain.llm.LlmResponse;
import dev.dblens.plan.Fixtures;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(AiController.class)
@Import({GlobalExceptionHandler.class, WebConfig.class, PlanParserConfig.class, AiConfig.class, DemoModelResolver.class})
@EnableConfigurationProperties({DbLensProperties.class, AiProperties.class})
@TestPropertySource(properties = {
        "dblens.ai.demo.provider=GROQ",
        "dblens.ai.demo.model=demo-model",
        "dblens.ai.demo.api-key=demo-key-not-real",
        "dblens.ai.demo.per-client-daily=2",
        "dblens.ai.demo.global-daily=100"})
class AiControllerTest {

    private static final String ANSWER = "{\"summary\": \"The scan on table_1 dominates.\","
            + " \"facts\": [{\"text\": \"It reads 200,000 rows and returns 4,000.\", \"nodeIds\": [\"n1\"]}],"
            + " \"hypotheses\": [], \"nextSteps\": [\"Test an index on table_1 (col_3).\"]}";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper mapper;

    @MockitoBean
    ProviderFactory providers;

    private LlmProvider fake(String answer) {
        return new LlmProvider() {
            public String name() {
                return "Fake";
            }

            public LlmResponse complete(LlmRequest request) {
                return new LlmResponse(answer, "fake-1");
            }

            public List<String> listModels() {
                return List.of("fake-1", "fake-2");
            }
        };
    }

    @BeforeEach
    void setUp() {
        when(providers.forDemo()).thenReturn(fake(ANSWER));
        when(providers.forUser(any())).thenReturn(fake(ANSWER));
    }

    private ObjectNode body(String scopeType) throws Exception {
        ObjectNode body = mapper.createObjectNode();
        body.put("plan", Fixtures.plan("hash-join.json"));
        body.putObject("scope").put("type", scopeType);
        return body;
    }

    private ResultActions postJson(String path, Object body, String ip) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                }));
    }

    @Test
    void statusReportsTheDemoWithoutRevealingTheKey() throws Exception {
        mvc.perform(get("/api/v1/ai/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demoAvailable").value(true))
                .andExpect(jsonPath("$.demoProvider").value("Groq"))
                .andExpect(jsonPath("$.demoModel").value("demo-model"))
                .andExpect(jsonPath("$.demoRemainingToday").value(2))
                .andExpect(jsonPath("$.customEndpointsAllowed").value(false))
                .andExpect(jsonPath("$.presets[?(@.id == 'GROQ')].serverSide").value(true))
                .andExpect(jsonPath("$.presets[?(@.id == 'OLLAMA')].serverSide").value(false))
                .andExpect(jsonPath("$..apiKey").doesNotExist());
    }

    @Test
    void demoExplanationRestoresNamesAndVerifiesNumbers() throws Exception {
        postJson("/api/v1/plans/explain", body("PLAN"), "10.0.0.1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.structured").value(true))
                .andExpect(jsonPath("$.anonymized").value(true))
                .andExpect(jsonPath("$.summary").value("The scan on orders dominates."))
                .andExpect(jsonPath("$.facts[0].verified").value(true))
                .andExpect(jsonPath("$.facts[0].nodeIds[0]").value("n1"))
                .andExpect(jsonPath("$.nextSteps[0]").value("Test an index on orders (status)."))
                .andExpect(jsonPath("$.verification.allNumbersVerified").value(true));
    }

    @Test
    void demoIsLimitedPerVisitorPerDay() throws Exception {
        postJson("/api/v1/plans/explain", body("PLAN"), "10.0.0.2").andExpect(status().isOk());
        postJson("/api/v1/plans/explain", body("PLAN"), "10.0.0.2").andExpect(status().isOk());
        postJson("/api/v1/plans/explain", body("PLAN"), "10.0.0.2")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("DEMO_LIMIT_REACHED"));
        postJson("/api/v1/plans/explain", body("PLAN"), "10.0.0.3").andExpect(status().isOk());
    }

    @Test
    void demoDoesNotChargeTheVisitorForProviderOutages() throws Exception {
        when(providers.forDemo()).thenReturn(new LlmProvider() {
            public String name() {
                return "Down";
            }

            public LlmResponse complete(LlmRequest request) {
                throw new LlmException(LlmException.Kind.UNAVAILABLE, "Down had a server error (HTTP 503).");
            }

            public List<String> listModels() {
                return List.of();
            }
        });
        for (int i = 0; i < 3; i++) {
            postJson("/api/v1/plans/explain", body("PLAN"), "10.0.0.4")
                    .andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.code").value("AI_PROVIDER_ERROR"));
        }
    }

    @Test
    void demoSwitchesToAnAvailableModelWhenTheConfiguredOneIsRetired() throws Exception {
        java.util.List<String> modelsUsed = new java.util.ArrayList<>();
        when(providers.forDemo()).thenReturn(new LlmProvider() {
            public String name() {
                return "Groq (DBLens demo)";
            }

            public LlmResponse complete(LlmRequest request) {
                modelsUsed.add(request.model());
                if (request.model().equals("demo-model")) {
                    throw new LlmException(LlmException.Kind.CONFIGURATION, "unknown model (HTTP 404)");
                }
                return new LlmResponse(ANSWER, request.model());
            }

            public List<String> listModels() {
                return List.of("whisper-large-v3", "openai/gpt-oss-120b");
            }
        });
        postJson("/api/v1/plans/explain", body("PLAN"), "10.0.0.10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model").value("openai/gpt-oss-120b"));
        org.junit.jupiter.api.Assertions.assertEquals(List.of("demo-model", "openai/gpt-oss-120b"), modelsUsed);
        mvc.perform(get("/api/v1/ai/status")).andExpect(jsonPath("$.demoModel").value("openai/gpt-oss-120b"));
    }

    @Test
    void userProviderIsUsedWhenGiven() throws Exception {
        ObjectNode body = body("NODE");
        ((ObjectNode) body.get("scope")).put("nodeId", "n1");
        body.putObject("provider").put("preset", "GROQ").put("model", "m").put("apiKey", "user-key-not-real");
        postJson("/api/v1/plans/explain", body, "10.0.0.5")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("Fake"));
    }

    @Test
    void providerErrorsBecomeProblemDetails() throws Exception {
        when(providers.forUser(any())).thenThrow(new LlmException(LlmException.Kind.AUTHENTICATION,
                "Groq rejected the API key (HTTP 401)."));
        ObjectNode body = body("PLAN");
        body.putObject("provider").put("preset", "GROQ").put("model", "m").put("apiKey", "bad");
        postJson("/api/v1/plans/explain", body, "10.0.0.6")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AI_AUTHENTICATION"))
                .andExpect(jsonPath("$.reason").value("AUTHENTICATION"));
    }

    @Test
    void explainsAnIndexRecommendation() throws Exception {
        ObjectNode body = body("RECOMMENDATION");
        ((ObjectNode) body.get("scope")).put("recommendationIndex", 0);
        postJson("/api/v1/plans/explain", body, "10.0.0.11")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.structured").value(true));
        ((ObjectNode) body.get("scope")).put("recommendationIndex", 7);
        postJson("/api/v1/plans/explain", body, "10.0.0.11")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void invalidScopeIsABadRequest() throws Exception {
        ObjectNode body = body("NODE");
        ((ObjectNode) body.get("scope")).put("nodeId", "n99");
        postJson("/api/v1/plans/explain", body, "10.0.0.7")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void browserFlowPreparesMessagesAndVerifiesTheLocalAnswer() throws Exception {
        postJson("/api/v1/plans/explain/prepare", body("PLAN"), "10.0.0.8")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anonymized").value(false))
                .andExpect(jsonPath("$.messages[0].role").value("system"))
                .andExpect(jsonPath("$.messages[1].content").value(org.hamcrest.Matchers.containsString("orders")));

        ObjectNode complete = body("PLAN");
        complete.put("answer", "{\"summary\": \"orders scan takes 999 ms\"}");
        complete.put("model", "llama-local");
        postJson("/api/v1/plans/explain/complete", complete, "10.0.0.8")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provider").value("Ollama (your computer)"))
                .andExpect(jsonPath("$.model").value("llama-local"))
                .andExpect(jsonPath("$.verification.allNumbersVerified").value(false))
                .andExpect(jsonPath("$.verification.unverifiedNumbers[0]").value("999 ms"));
    }

    @Test
    void listsModelsForTheUsersProvider() throws Exception {
        ObjectNode body = mapper.createObjectNode();
        body.putObject("provider").put("preset", "GROQ").put("apiKey", "user-key-not-real");
        postJson("/api/v1/ai/models", body, "10.0.0.9")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.models[1]").value("fake-2"));
    }
}
