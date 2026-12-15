package dev.dblens;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Keeps domain logic independent of the framework, so the parser, analyzer and advisor stay
 * testable without Spring and reusable from the planned CLI and MCP server.
 */
@AnalyzeClasses(packages = "dev.dblens", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String[] DOMAIN = {
        "dev.dblens.plan..", "dev.dblens.analysis..", "dev.dblens.recommendation..", "dev.dblens.comparison..",
        "dev.dblens.explain..", "dev.dblens.eval..", "dev.dblens.report.."};

    @ArchTest
    static final ArchRule domainDoesNotDependOnSpring = noClasses()
            .that().resideInAnyPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..")
            .because("the parser, analyzer, advisor and explanation engine must be usable and testable without Spring");

    @ArchTest
    static final ArchRule domainDoesNotDependOnWebLayer = noClasses()
            .that().resideInAnyPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage("dev.dblens.api..", "dev.dblens.config..")
            .because("dependencies point inwards: api and config use the domain, never the reverse");

    @ArchTest
    static final ArchRule layersPointInwards = noClasses()
            .that().resideInAnyPackage("dev.dblens.plan..")
            .should().dependOnClassesThat().resideInAnyPackage("dev.dblens.analysis..", "dev.dblens.recommendation..")
            .because("plan model <- analysis <- recommendation");

    @ArchTest
    static final ArchRule analysisDoesNotDependOnRecommendation = noClasses()
            .that().resideInAnyPackage("dev.dblens.analysis..")
            .should().dependOnClassesThat().resideInAnyPackage("dev.dblens.recommendation..")
            .because("recommendations are built from findings, not the other way round");

    @ArchTest
    static final ArchRule deterministicAnalysisDoesNotDependOnAi = noClasses()
            .that().resideInAnyPackage("dev.dblens.plan..", "dev.dblens.analysis..", "dev.dblens.recommendation..",
                    "dev.dblens.comparison..")
            .should().dependOnClassesThat().resideInAnyPackage("dev.dblens.explain..")
            .because("core analysis must work without any AI provider");
}
