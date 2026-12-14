package dev.dblens.health;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Reports whether the service and its database are usable. When the app runs without a database
 * (profile "nodb"), the database is reported as DISABLED and the service as UP.
 */
@Service
public class HealthService {

    private static final Logger log = LoggerFactory.getLogger(HealthService.class);

    private final JdbcTemplate jdbcTemplate;
    private final String version;

    public HealthService(ObjectProvider<JdbcTemplate> jdbcTemplate, ObjectProvider<BuildProperties> buildProperties) {
        this.jdbcTemplate = jdbcTemplate.getIfAvailable();
        BuildProperties props = buildProperties.getIfAvailable();
        this.version = props != null ? props.getVersion() : "dev";
    }

    public HealthReport check() {
        ComponentStatus database = jdbcTemplate == null ? new ComponentStatus(Status.DISABLED) : checkDatabase();
        Status overall = database.status() == Status.DOWN ? Status.DOWN : Status.UP;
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

    /** DISABLED: the app runs without a database (nothing it does today needs one). */
    public enum Status { UP, DOWN, DISABLED }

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
