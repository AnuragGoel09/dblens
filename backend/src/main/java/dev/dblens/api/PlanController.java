package dev.dblens.api;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
import dev.dblens.recommendation.IndexAdvisor;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/plans")
public class PlanController {

    private final PlanParser parser;
    private final PlanAnalyzer analyzer;
    private final IndexAdvisor advisor;

    public PlanController(PlanParser parser, PlanAnalyzer analyzer, IndexAdvisor advisor) {
        this.parser = parser;
        this.analyzer = analyzer;
        this.advisor = advisor;
    }

    /**
     * Parses a plan, runs the deterministic analyzer and builds index recommendations. Stateless:
     * the plan is not stored, and no SQL is ever executed. Unreadable plans return 422 with code
     * {@code UNPARSEABLE_PLAN} (see {@link GlobalExceptionHandler}).
     */
    @PostMapping(path = "/analyze", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AnalysisResponse analyze(@Valid @RequestBody AnalyzeRequest request) {
        ParsedPlan plan = parser.parse(request.plan());
        AnalysisResult analysis = analyzer.analyze(plan);
        return AnalysisResponse.of(plan, analysis, advisor.recommend(plan, analysis.findings()));
    }
}
