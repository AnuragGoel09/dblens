package dev.dblens.api;

import dev.dblens.health.HealthService;
import dev.dblens.health.HealthService.HealthReport;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class HealthController {

    private final HealthService healthService;

    public HealthController(HealthService healthService) {
        this.healthService = healthService;
    }

    /**
     * Returns 200 when the service and database are up, 503 otherwise, so load balancers and
     * Docker health checks can rely on the status code alone.
     */
    @GetMapping("/health")
    public ResponseEntity<HealthReport> health() {
        HealthReport report = healthService.check();
        HttpStatus status = report.status() == HealthService.Status.UP
                ? HttpStatus.OK
                : HttpStatus.SERVICE_UNAVAILABLE;
        return ResponseEntity.status(status).body(report);
    }

    /**
     * For keep-alive pingers (e.g. cron-job.org, which rejects large responses): 204 with no body, and no
     * other work. Any request keeps a free Render instance awake.
     */
    @GetMapping("/ping")
    public ResponseEntity<Void> ping() {
        return ResponseEntity.noContent().build();
    }
}
