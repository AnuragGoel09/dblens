package dev.dblens.api;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.dblens.config.DbLensProperties;
import dev.dblens.config.WebConfig;
import dev.dblens.health.HealthService;
import dev.dblens.health.HealthService.ComponentStatus;
import dev.dblens.health.HealthService.HealthReport;
import dev.dblens.health.HealthService.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(HealthController.class)
@Import({GlobalExceptionHandler.class, WebConfig.class})
@EnableConfigurationProperties(DbLensProperties.class)
class HealthControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    HealthService healthService;

    @Test
    void returns200WhenDatabaseIsUp() throws Exception {
        when(healthService.check()).thenReturn(
                new HealthReport(Status.UP, "0.1.0", new ComponentStatus(Status.UP)));

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.version").value("0.1.0"))
                .andExpect(jsonPath("$.database.status").value("UP"));
    }

    @Test
    void returns503WhenDatabaseIsDown() throws Exception {
        when(healthService.check()).thenReturn(
                new HealthReport(Status.DOWN, "0.1.0", new ComponentStatus(Status.DOWN)));

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.database.status").value("DOWN"));
    }

    @Test
    void returns200WhenRunningWithoutADatabase() throws Exception {
        when(healthService.check()).thenReturn(
                new HealthReport(Status.UP, "0.1.0", new ComponentStatus(Status.DISABLED)));

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database.status").value("DISABLED"));
    }

    @Test
    void pingAnswersWithNoContentAndDoesNoOtherWork() throws Exception {
        mvc.perform(get("/api/v1/ping"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        org.mockito.Mockito.verifyNoInteractions(healthService);
    }

    @Test
    void unsupportedMethodReturnsProblemDetailWithoutStackTrace() throws Exception {
        mvc.perform(post("/api/v1/health"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.trace").doesNotExist())
                .andExpect(jsonPath("$.exception").doesNotExist());
    }
}
