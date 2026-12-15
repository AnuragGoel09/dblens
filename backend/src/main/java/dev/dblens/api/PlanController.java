package dev.dblens.api;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.comparison.PlanComparer;
import dev.dblens.report.MarkdownReport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.ResponseEntity;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.parser.PlanParseException;
import dev.dblens.plan.parser.PlanParser;
import com.fasterxml.jackson.databind.JsonNode;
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
    private final PlanComparer comparer;
    private final MarkdownReport reports = new MarkdownReport();
    private final String version;

    public PlanController(PlanParser parser, PlanAnalyzer analyzer, IndexAdvisor advisor, PlanComparer comparer,
                          ObjectProvider<BuildProperties> buildProperties) {
        this.parser = parser;
        this.analyzer = analyzer;
        this.advisor = advisor;
        this.comparer = comparer;
        BuildProperties props = buildProperties.getIfAvailable();
        this.version = props != null ? props.getVersion() : null;
    }

    private static final MediaType MARKDOWN = MediaType.parseMediaType("text/markdown;charset=UTF-8");

    /** The analysis as a Markdown report, for a pull request, issue or ticket. Nothing is stored. */
    @PostMapping(path = "/report", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> report(@Valid @RequestBody ReportRequest request) {
        ParsedPlan plan = parser.parse(request.plan());
        AnalysisResult analysis = analyzer.analyze(plan);
        String md = reports.analysis(plan, analysis, advisor.recommend(plan, analysis.findings()),
                new MarkdownReport.Options(request.title(), Boolean.TRUE.equals(request.anonymize()), version));
        return ResponseEntity.ok().contentType(MARKDOWN).body(md);
    }

    /** A before/after comparison as a Markdown report. */
    @PostMapping(path = "/compare/report", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> compareReport(@Valid @RequestBody CompareReportRequest request) {
        ParsedPlan before = parseSide(request.before(), "before");
        ParsedPlan after = parseSide(request.after(), "after");
        AnalysisResult ba = analyzer.analyze(before);
        AnalysisResult aa = analyzer.analyze(after);
        String md = reports.comparison(before, ba, after, aa, comparer.compare(before, ba, after, aa),
                new MarkdownReport.Options(request.title(), Boolean.TRUE.equals(request.anonymize()), version));
        return ResponseEntity.ok().contentType(MARKDOWN).body(md);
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

    /**
     * Analyzes two plans of the same query, before and after a change, and compares them. Stateless, and
     * never executes SQL. If either plan is unreadable, the error says which one.
     */
    @PostMapping(path = "/compare", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CompareResponse compare(@Valid @RequestBody CompareRequest request) {
        ParsedPlan before = parseSide(request.before(), "before");
        ParsedPlan after = parseSide(request.after(), "after");
        AnalysisResult beforeAnalysis = analyzer.analyze(before);
        AnalysisResult afterAnalysis = analyzer.analyze(after);
        return new CompareResponse(
                AnalysisResponse.of(before, beforeAnalysis, advisor.recommend(before, beforeAnalysis.findings())),
                AnalysisResponse.of(after, afterAnalysis, advisor.recommend(after, afterAnalysis.findings())),
                comparer.compare(before, beforeAnalysis, after, afterAnalysis));
    }

    /** Parses one side of a comparison, naming the side in any error. Shared with the AI comparison endpoints. */
    static ParsedPlan parseSide(PlanParser parser, JsonNode input, String side) {
        try {
            return parser.parse(input);
        } catch (PlanParseException e) {
            throw new PlanParseException(e.reason(), "The \"" + side + "\" plan: " + e.getMessage(),
                    e.path() == null ? side : side + e.path().replaceFirst("^\\$", ""));
        }
    }

    private ParsedPlan parseSide(JsonNode input, String side) {
        return parseSide(parser, input, side);
    }
}
