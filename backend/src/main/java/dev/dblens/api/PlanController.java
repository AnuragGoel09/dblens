package dev.dblens.api;

import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParser;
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

    public PlanController(PlanParser parser) {
        this.parser = parser;
    }

    /**
     * Parses a plan and returns its structure and plan-wide metrics. Stateless: the plan is not
     * stored. Unreadable plans return 422 with code {@code UNPARSEABLE_PLAN} (see
     * {@link GlobalExceptionHandler}).
     */
    @PostMapping(path = "/analyze", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AnalysisResponse analyze(@Valid @RequestBody AnalyzeRequest request) {
        ParsedPlan plan = parser.parse(request.plan());
        return AnalysisResponse.of(plan);
    }
}
