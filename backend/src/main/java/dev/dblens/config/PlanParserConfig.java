package dev.dblens.config;

import dev.dblens.plan.parser.ParserLimits;
import dev.dblens.plan.parser.PlanParser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the framework-free parser into Spring, applying the configured limits. */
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
}
