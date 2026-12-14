package dev.dblens;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Starts the full application against a real PostgreSQL in Docker.
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        // Small limit so the oversized-body test needs only a few KB (large bodies make Tomcat
        // close the connection mid-upload, which turns a clean 413 into a flaky client error).
        properties = "dblens.max-request-bytes=1024")
class HealthEndpointIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    TestRestTemplate rest;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void healthReportsDatabaseUp() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/api/v1/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("status").asText()).isEqualTo("UP");
        assertThat(response.getBody().get("database").get("status").asText()).isEqualTo("UP");
    }

    @Test
    void flywayBaselineMigrationRan() {
        String value = jdbcTemplate.queryForObject(
                "SELECT value FROM app_info WHERE key = 'schema_baseline'", String.class);
        assertThat(value).isEqualTo("1");
    }

    @Test
    void oversizedBodyIsRejectedWith413() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"plan\":\"" + "x".repeat(4 * 1024) + "\"}";

        ResponseEntity<JsonNode> response = rest.postForEntity(
                "/api/v1/health", new HttpEntity<>(body, headers), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getBody().get("code").asText()).isEqualTo("PAYLOAD_TOO_LARGE");
    }

    @Test
    void analyzeEndpointParsesAPlanEndToEnd() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"plan\": [{\"Plan\": {\"Node Type\": \"Seq Scan\", \"Relation Name\": \"t\","
                + " \"Total Cost\": 10.5, \"Actual Rows\": 3, \"Actual Loops\": 1}, \"Execution Time\": 0.2}]}";

        ResponseEntity<JsonNode> response = rest.postForEntity(
                "/api/v1/plans/analyze", new HttpEntity<>(body, headers), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().at("/plan/nodeType").asText()).isEqualTo("Seq Scan");
        assertThat(response.getBody().at("/metrics/executionTimeMs").asDouble()).isEqualTo(0.2);
        assertThat(response.getBody().at("/metrics/sharedHitBlocks").isMissingNode()).isTrue();
    }

    @Test
    void unknownPathReturnsProblemDetail() {
        ResponseEntity<JsonNode> response = rest.getForEntity("/api/v1/does-not-exist", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().get("code").asText()).isEqualTo("NOT_FOUND");
        assertThat(response.getBody().has("trace")).isFalse();
    }
}
