package dev.dblens.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Application settings under the {@code dblens} prefix.
 *
 * @param maxRequestBytes  largest accepted request body; EXPLAIN JSON for very large plans fits well
 *                         under the 2 MiB default
 * @param maxJsonDepth     deepest accepted JSON nesting; each plan level uses two (an object inside a
 *                         "Plans" array), so 1000 allows plans far deeper than seen in practice
 * @param maxPlanNodes     most nodes accepted in one plan
 * @param corsAllowedOrigins origins allowed to call the API from a browser (the dev server)
 */
@Validated
@ConfigurationProperties(prefix = "dblens")
public record DbLensProperties(
        @Min(1024) @Max(50L * 1024 * 1024) long maxRequestBytes,
        @Min(10) @Max(2000) int maxJsonDepth,
        @Min(1) @Max(1_000_000) int maxPlanNodes,
        List<String> corsAllowedOrigins) {

    public DbLensProperties {
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
    }
}
