package dev.dblens.health;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Reports whether the service and its database are usable.
 */
@Service
public class HealthService {

    private static final Logger log = LoggerFactory.getLogger(HealthService.class);

    private final JdbcTemplate jdbcTemplate;
    private final String version;

    public HealthService(JdbcTemplate jdbcTemplate, ObjectProvider<BuildProperties> buildProperties) {
        this.jdbcTemplate = jdbcTemplate;
        BuildProperties props = buildProperties.getIfAvailable();
        this.version = props != null ? props.getVersion() : "dev";
    }

    public HealthReport check() {
        ComponentStatus database = checkDatabase();
        Status overall = database.status() == Status.UP ? Status.UP : Status.DOWN;
        return new HealthReport(overall, version, database);
    }

    private ComponentStatus checkDatabase() {
        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return one != null && one == 1 ? ComponentStatus.up() : ComponentStatus.down();
        } catch (RuntimeException e) {
            // Log the cause for operators; never return it to clients.
            log.warn("Database health check failed: {}", e.getClass().getSimpleName());
            return ComponentStatus.down();
        }
    }

    public enum Status { UP, DOWN }

    public record ComponentStatus(Status status) {
        static ComponentStatus up() {
            return new ComponentStatus(Status.UP);
        }

        static ComponentStatus down() {
            return new ComponentStatus(Status.DOWN);
        }
    }

    public record HealthReport(Status status, String version, ComponentStatus database) {}
}
