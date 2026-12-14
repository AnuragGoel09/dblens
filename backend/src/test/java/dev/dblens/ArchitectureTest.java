package dev.dblens;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Keeps domain logic independent of the framework, so the parser and (from PR 3) the analyzer stay
 * testable without Spring and reusable from the planned CLI.
 */
@AnalyzeClasses(packages = "dev.dblens", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domainDoesNotDependOnSpring = noClasses()
            .that().resideInAPackage("dev.dblens.plan..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..")
            .because("the parser and plan model must be usable and testable without Spring");

    @ArchTest
    static final ArchRule domainDoesNotDependOnWebLayer = noClasses()
            .that().resideInAPackage("dev.dblens.plan..")
            .should().dependOnClassesThat().resideInAnyPackage("dev.dblens.api..", "dev.dblens.config..")
            .because("dependencies point inwards: api and config use the domain, never the reverse");
}
