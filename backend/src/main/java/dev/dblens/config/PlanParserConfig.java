package dev.dblens.config;

import dev.dblens.analysis.PlanAnalyzer;
import dev.dblens.comparison.PlanComparer;
import dev.dblens.plan.parser.ParserLimits;
import dev.dblens.plan.parser.PlanParser;
import dev.dblens.recommendation.IndexAdvisor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free parser, analyzer and index advisor into Spring. */
@Configuration
public class PlanParserConfig {

    @Bean
    PlanParser planParser(DbLensProperties properties) {
        return new PlanParser(new ParserLimits(
                properties.maxPlanNodes(),
                ParserLimits.DEFAULT.maxDepth(),
                properties.maxJsonDepth(),
                (int) Math.min(Integer.MAX_VALUE, properties.maxRequestBytes())));
    }

    @Bean
    PlanAnalyzer planAnalyzer() {
        return new PlanAnalyzer();
    }

    @Bean
    IndexAdvisor indexAdvisor() {
        return new IndexAdvisor();
    }

    @Bean
    PlanComparer planComparer() {
        return new PlanComparer();
    }
}
