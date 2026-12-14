package dev.dblens.api;

import com.fasterxml.jackson.databind.JsonNode;
import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.config.AiProperties;
import dev.dblens.explain.AgentAnswer;
import dev.dblens.explain.AgentRequest;
import dev.dblens.explain.ComparisonExplainer;
import dev.dblens.explain.DemoQuota;
import dev.dblens.explain.Explanation;
import dev.dblens.explain.ExplanationRequest;
import dev.dblens.explain.ExplanationScope;
import dev.dblens.explain.ExplanationService;
import dev.dblens.explain.PlanAgent;
import dev.dblens.explain.Review;
import dev.dblens.explain.ReviewService;
import dev.dblens.explain.llm.ChatMessage;
import dev.dblens.explain.llm.EndpointPolicy;
import dev.dblens.explain.llm.LlmException;
import dev.dblens.explain.llm.LlmProvider;
import dev.dblens.explain.llm.ProviderPreset;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Optional AI explanations. Everything here is stateless: the plan is re-parsed and re-analyzed from
 * the request (cheap and deterministic), so the server never trusts findings sent by the client and
 * never stores plans, keys or answers.
 */
@RestController
public class AiController {

    private final PlanParser parser;
    private final PlanAnalyzer analyzer;
    private final ExplanationService explanations;
    private final ProviderFactory providers;
    private final DemoQuota quota;
    private final AiProperties properties;
    private final EndpointPolicy policy;
    private final DemoModelResolver demoModels;
    private final PlanAgent agent;
    private final ReviewService reviews;
    private final ComparisonExplainer comparisons;

    public AiController(PlanParser parser, PlanAnalyzer analyzer, ExplanationService explanations,
                        ProviderFactory providers, DemoQuota quota, AiProperties properties, EndpointPolicy policy,
                        DemoModelResolver demoModels, PlanAgent agent, ReviewService reviews,
                        ComparisonExplainer comparisons) {
        this.comparisons = comparisons;
        this.agent = agent;
        this.reviews = reviews;
        this.parser = parser;
        this.analyzer = analyzer;
        this.explanations = explanations;
        this.providers = providers;
        this.quota = quota;
        this.properties = properties;
        this.policy = policy;
        this.demoModels = demoModels;
    }

    // ---- request and response shapes ----

    public record Scope(@NotNull String type, String nodeId, Integer findingIndex, Integer recommendationIndex) {

        ExplanationScope toScope() {
            return switch (type.toUpperCase(Locale.ROOT)) {
                case "PLAN" -> ExplanationScope.plan();
                case "NODE" -> ExplanationScope.node(nodeId);
                case "FINDING" -> ExplanationScope.finding(findingIndex == null ? -1 : findingIndex);
                case "RECOMMENDATION" -> ExplanationScope.recommendation(recommendationIndex == null ? -1 : recommendationIndex);
                default -> throw new IllegalArgumentException("scope.type must be PLAN, NODE, FINDING or RECOMMENDATION.");
            };
        }
    }

    /**
     * @param provider  the user's own provider; omit to use the free demo (if offered)
     * @param anonymize defaults to true
     */
    public record ExplainBody(
            @NotNull(message = "is required") JsonNode plan,
            @NotNull(message = "is required") @Valid Scope scope,
            @Size(max = ExplanationRequest.MAX_QUESTION_CHARS) String question,
            Boolean anonymize,
            ProviderFactory.ProviderSettings provider) {}

    public record PrepareResponse(List<ChatMessage> messages, boolean anonymized) {}

    public record CompleteBody(
            @NotNull(message = "is required") JsonNode plan,
            @NotNull(message = "is required") @Valid Scope scope,
            @Size(max = ExplanationRequest.MAX_QUESTION_CHARS) String question,
            Boolean anonymize,
            @NotNull(message = "is required") @Size(max = 100_000) String answer,
            @Size(max = 200) String model) {}

    /** A question for "Ask the plan". The conversation lives in the browser and is sent back each time. */
    public record AskBody(
            @NotNull(message = "is required") JsonNode plan,
            @NotNull(message = "is required") @Size(min = 1, max = AgentRequest.MAX_QUESTION_CHARS) String question,
            @Size(max = 40) List<AgentRequest.Turn> history,
            Boolean anonymize,
            ProviderFactory.ProviderSettings provider) {}

    public record ReviewBody(
            @NotNull(message = "is required") JsonNode plan,
            Boolean anonymize,
            ProviderFactory.ProviderSettings provider) {}

    public record ReviewCompleteBody(
            @NotNull(message = "is required") JsonNode plan,
            Boolean anonymize,
            @NotNull(message = "is required") @Size(max = 100_000) String answer,
            @Size(max = 200) String model) {}

    /** An AI summary of a before/after comparison. */
    public record CompareExplainBody(
            @NotNull(message = "is required") JsonNode before,
            @NotNull(message = "is required") JsonNode after,
            @Size(max = ExplanationRequest.MAX_QUESTION_CHARS) String question,
            Boolean anonymize,
            ProviderFactory.ProviderSettings provider) {}

    public record CompareCompleteBody(
            @NotNull(message = "is required") JsonNode before,
            @NotNull(message = "is required") JsonNode after,
            @Size(max = ExplanationRequest.MAX_QUESTION_CHARS) String question,
            Boolean anonymize,
            @NotNull(message = "is required") @Size(max = 100_000) String answer,
            @Size(max = 200) String model) {}

    public record ModelsBody(@NotNull(message = "is required") ProviderFactory.ProviderSettings provider) {}

    public record ModelsResponse(List<String> models) {}

    public record PresetInfo(String id, String name, String baseUrl, boolean requiresKey, boolean serverSide) {}

    public record AiStatus(boolean demoAvailable, String demoProvider, String demoModel, int demoRemainingToday,
                           int demoDailyLimit, boolean customEndpointsAllowed, List<PresetInfo> presets) {}

    // ---- endpoints ----

    @GetMapping("/api/v1/ai/status")
    public AiStatus status(HttpServletRequest http) {
        AiProperties.Demo demo = properties.demo();
        boolean available = demo.configured();
        List<PresetInfo> presets = Arrays.stream(ProviderPreset.values())
                .map(p -> new PresetInfo(p.name(), p.displayName(), p.baseUrl() == null ? null : p.baseUrl().toString(),
                        p.requiresKey(), p.isPublicCloud() || policy.allowsCustomEndpoints()))
                .toList();
        return new AiStatus(available, available ? ProviderFactory.preset(demo.provider()).displayName() : null,
                available ? demoModels.current() : null, available ? quota.remaining(clientId(http)) : 0,
                demo.perClientDaily(), policy.allowsCustomEndpoints(), presets);
    }

    @PostMapping(path = "/api/v1/plans/explain", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Explanation explain(@Valid @RequestBody ExplainBody body, HttpServletRequest http) {
        ParsedPlan plan = parser.parse(body.plan());
        AnalysisResult analysis = analyzer.analyze(plan);
        ExplanationRequest request = new ExplanationRequest(body.scope().toScope(), body.question(),
                body.anonymize() == null || body.anonymize());

        if (body.provider() != null) {
            LlmProvider provider = providers.forUser(body.provider());
            return explanations.explain(plan, analysis, request, provider, body.provider().model());
        }

        // The demo always anonymizes: free tiers may use prompts to improve the provider's models.
        ExplanationRequest demoRequest = new ExplanationRequest(request.scope(), request.question(), true);
        return withDemo(http, (demo, model) -> explanations.explain(plan, analysis, demoRequest, demo, model));
    }

    /** "Ask the plan": a question answered by a model that can look things up in the plan. */
    @PostMapping(path = "/api/v1/plans/ask", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AgentAnswer ask(@Valid @RequestBody AskBody body, HttpServletRequest http) {
        ParsedPlan plan = parser.parse(body.plan());
        AnalysisResult analysis = analyzer.analyze(plan);
        if (body.provider() != null) {
            AgentRequest request = new AgentRequest(body.history(), body.question(), body.anonymize() == null || body.anonymize());
            return agent.ask(plan, analysis, request, providers.forUser(body.provider()), body.provider().model());
        }
        AgentRequest demoRequest = new AgentRequest(body.history(), body.question(), true);
        return withDemo(http, (demo, model) -> agent.ask(plan, analysis, demoRequest, demo, model));
    }

    /** An AI second opinion on the rule-based findings and index recommendations. */
    @PostMapping(path = "/api/v1/plans/review", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Review review(@Valid @RequestBody ReviewBody body, HttpServletRequest http) {
        ParsedPlan plan = parser.parse(body.plan());
        AnalysisResult analysis = analyzer.analyze(plan);
        if (body.provider() != null) {
            return reviews.review(plan, analysis, body.anonymize() == null || body.anonymize(),
                    providers.forUser(body.provider()), body.provider().model());
        }
        return withDemo(http, (demo, model) -> reviews.review(plan, analysis, true, demo, model));
    }

    @PostMapping(path = "/api/v1/plans/review/prepare", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PrepareResponse prepareReview(@Valid @RequestBody ReviewBody body) {
        ParsedPlan plan = parser.parse(body.plan());
        boolean anonymize = body.anonymize() != null && body.anonymize();
        return new PrepareResponse(reviews.prepare(plan, analyzer.analyze(plan), anonymize).messages(), anonymize);
    }

    @PostMapping(path = "/api/v1/plans/review/complete", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Review completeReview(@Valid @RequestBody ReviewCompleteBody body) {
        ParsedPlan plan = parser.parse(body.plan());
        ReviewService.Prompt prompt = reviews.prepare(plan, analyzer.analyze(plan), body.anonymize() != null && body.anonymize());
        return reviews.finish(prompt, body.answer(), "Ollama (your computer)", body.model());
    }

    /** An AI explanation of what changed between two plans of the same query. */
    @PostMapping(path = "/api/v1/plans/compare/explain", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Explanation explainComparison(@Valid @RequestBody CompareExplainBody body, HttpServletRequest http) {
        ParsedPlan before = PlanController.parseSide(parser, body.before(), "before");
        ParsedPlan after = PlanController.parseSide(parser, body.after(), "after");
        AnalysisResult ba = analyzer.analyze(before);
        AnalysisResult aa = analyzer.analyze(after);
        if (body.provider() != null) {
            return comparisons.explain(before, ba, after, aa, body.question(), body.anonymize() == null || body.anonymize(),
                    providers.forUser(body.provider()), body.provider().model());
        }
        return withDemo(http, (demo, model) -> comparisons.explain(before, ba, after, aa, body.question(), true, demo, model));
    }

    @PostMapping(path = "/api/v1/plans/compare/explain/prepare", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PrepareResponse prepareComparison(@Valid @RequestBody CompareExplainBody body) {
        ParsedPlan before = PlanController.parseSide(parser, body.before(), "before");
        ParsedPlan after = PlanController.parseSide(parser, body.after(), "after");
        boolean anonymize = body.anonymize() != null && body.anonymize();
        return new PrepareResponse(comparisons.prepare(before, analyzer.analyze(before), after, analyzer.analyze(after),
                body.question(), anonymize).messages(), anonymize);
    }

    @PostMapping(path = "/api/v1/plans/compare/explain/complete", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Explanation completeComparison(@Valid @RequestBody CompareCompleteBody body) {
        ParsedPlan before = PlanController.parseSide(parser, body.before(), "before");
        ParsedPlan after = PlanController.parseSide(parser, body.after(), "after");
        ExplanationService.Prompt prompt = comparisons.prepare(before, analyzer.analyze(before), after, analyzer.analyze(after),
                body.question(), body.anonymize() != null && body.anonymize());
        return comparisons.finish(prompt, body.answer(), "Ollama (your computer)", body.model());
    }

    /**
     * Runs one AI feature on the free demo: one unit of the visitor's daily allowance per request, a switch
     * to an available model if the configured one was retired, and no charge when the provider fails.
     */
    private <T> T withDemo(HttpServletRequest http, BiFunction<LlmProvider, String, T> call) {
        if (!properties.demo().configured()) {
            throw new LlmException(LlmException.Kind.CONFIGURATION,
                    "The free AI demo isn't available on this server. Add your own API key in Settings.");
        }
        String client = clientId(http);
        switch (quota.tryAcquire(client)) {
            case CLIENT_LIMIT -> throw new DemoLimitException("You've used today's " + quota.perClientDaily()
                    + " free AI requests. Add your own API key in Settings to keep going.");
            case GLOBAL_LIMIT -> throw new DemoLimitException(
                    "The free AI demo is busy today. Add your own API key in Settings to keep going.");
            case GRANTED -> { }
        }
        LlmProvider demo = providers.forDemo();
        String model = demoModels.current();
        try {
            try {
                return call.apply(demo, model);
            } catch (LlmException e) {
                // The configured model may have been retired: switch to an available one and retry once.
                String replacement = e.kind() == LlmException.Kind.CONFIGURATION ? demoModels.replacementFor(model, demo) : null;
                if (replacement == null) {
                    throw e;
                }
                return call.apply(demo, replacement);
            }
        } catch (LlmException e) {
            if (e.kind() != LlmException.Kind.BAD_RESPONSE) {
                quota.release(client); // don't charge the visitor for an outage
            }
            throw e;
        }
    }

    /** For a browser talking to the user's local Ollama: the exact messages to send. */
    @PostMapping(path = "/api/v1/plans/explain/prepare", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PrepareResponse prepare(@Valid @RequestBody ExplainBody body) {
        ParsedPlan plan = parser.parse(body.plan());
        ExplanationRequest request = new ExplanationRequest(body.scope().toScope(), body.question(),
                body.anonymize() != null && body.anonymize());
        ExplanationService.Prompt prompt = explanations.prepare(plan, analyzer.analyze(plan), request);
        return new PrepareResponse(prompt.messages(), request.anonymize());
    }

    /** The browser hands back the local model's answer for parsing and verification. */
    @PostMapping(path = "/api/v1/plans/explain/complete", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Explanation complete(@Valid @RequestBody CompleteBody body) {
        ParsedPlan plan = parser.parse(body.plan());
        ExplanationRequest request = new ExplanationRequest(body.scope().toScope(), body.question(),
                body.anonymize() != null && body.anonymize());
        ExplanationService.Prompt prompt = explanations.prepare(plan, analyzer.analyze(plan), request);
        return explanations.finish(prompt, body.answer(), "Ollama (your computer)", body.model());
    }

    @PostMapping(path = "/api/v1/ai/models", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ModelsResponse models(@Valid @RequestBody ModelsBody body) {
        return new ModelsResponse(providers.forUser(body.provider()).listModels());
    }

    private String clientId(HttpServletRequest http) {
        if (properties.demo().trustForwardedFor()) {
            String forwarded = http.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].strip();
            }
        }
        return http.getRemoteAddr();
    }

    /** The free demo's daily allowance is used up. */
    public static class DemoLimitException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public DemoLimitException(String message) {
            super(message);
        }
    }
}
