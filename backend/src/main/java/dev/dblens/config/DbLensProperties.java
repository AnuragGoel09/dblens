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
 * @param maxJsonDepth     deepest accepted JSON nesting; PostgreSQL plans nest a few levels per plan
 *                         node, so 200 allows plans far deeper than seen in practice
 * @param corsAllowedOrigins origins allowed to call the API from a browser (the dev server)
 */
@Validated
@ConfigurationProperties(prefix = "dblens")
public record DbLensProperties(
        @Min(1024) @Max(50L * 1024 * 1024) long maxRequestBytes,
        @Min(10) @Max(1000) int maxJsonDepth,
        List<String> corsAllowedOrigins) {

    public DbLensProperties {
        corsAllowedOrigins = corsAllowedOrigins == null ? List.of() : List.copyOf(corsAllowedOrigins);
    }
}
