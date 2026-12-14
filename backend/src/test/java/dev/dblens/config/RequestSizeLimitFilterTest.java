package dev.dblens.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** Plain unit test: no Spring context is started. */
class RequestSizeLimitFilterTest {

    private static final long LIMIT = 16;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter(LIMIT, objectMapper);

    @Test
    void passesRequestWithinLimit() throws Exception {
        MockHttpServletRequest request = jsonRequest("{\"a\":1}");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenBody = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) ->
                seenBody.set(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(seenBody.get()).isEqualTo("{\"a\":1}");
    }

    @Test
    void rejectsDeclaredContentLengthOverLimitWithoutCallingChain() throws Exception {
        MockHttpServletRequest request = jsonRequest("{\"plan\":\"" + "x".repeat(50) + "\"}");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> chainCalled = new AtomicReference<>(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled.get()).isFalse();
        assertPayloadTooLarge(response);
    }

    @Test
    void rejectsChunkedBodyThatExceedsLimitWhileReading() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/plans/analyze") {
            @Override
            public long getContentLengthLong() {
                return -1; // simulate Transfer-Encoding: chunked
            }
        };
        request.setContent(("{\"plan\":\"" + "x".repeat(50) + "\"}").getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) ->
                ((HttpServletRequest) req).getInputStream().readAllBytes());

        assertPayloadTooLarge(response);
    }

    private static MockHttpServletRequest jsonRequest(String body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/plans/analyze");
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private void assertPayloadTooLarge(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        assertThat(body.get("code").asText()).isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat(body.get("status").asInt()).isEqualTo(413);
    }
}
