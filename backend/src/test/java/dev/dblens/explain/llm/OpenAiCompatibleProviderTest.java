package dev.dblens.explain.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Against a real local HTTP server (JDK built-in), not mocks, so headers and bodies are exercised. */
class OpenAiCompatibleProviderTest {

    private static final String KEY = "test-key-not-real";
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private final List<JsonNode> requests = new ArrayList<>();
    private final AtomicReference<String> authHeader = new AtomicReference<>();

    private record Reply(int status, String body, String retryAfter) {
        Reply(int status, String body) {
            this(status, body, null);
        }
    }

    private OpenAiCompatibleProvider start(Function<JsonNode, Reply> handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", ex -> handle(ex, handler));
        server.createContext("/v1/models", ex -> {
            authHeader.set(ex.getRequestHeaders().getFirst("Authorization"));
            respond(ex, new Reply(200, "{\"data\":[{\"id\":\"model-b\"},{\"id\":\"model-a\"}]}"));
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/");
        return new OpenAiCompatibleProvider("TestAI", base, KEY, HttpClient.newHttpClient(), Duration.ofSeconds(2));
    }

    private void handle(HttpExchange ex, Function<JsonNode, Reply> handler) throws IOException {
        authHeader.set(ex.getRequestHeaders().getFirst("Authorization"));
        JsonNode body = mapper.readTree(ex.getRequestBody().readAllBytes());
        requests.add(body);
        respond(ex, handler.apply(body));
    }

    private static void respond(HttpExchange ex, Reply reply) throws IOException {
        byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
        if (reply.retryAfter() != null) {
            ex.getResponseHeaders().add("Retry-After", reply.retryAfter());
        }
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(reply.status(), bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private static LlmRequest request(boolean json) {
        return new LlmRequest("model-a", List.of(ChatMessage.system("sys"), ChatMessage.user("hello")), 0.2, 500, json);
    }

    private static String ok(String content) {
        return "{\"model\":\"model-a-2026\",\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":"
                + new ObjectMapper().valueToTree(content) + "}}]}";
    }

    @Test
    void sendsOpenAiShapedRequestWithBearerKeyAndReadsAnswer() throws Exception {
        OpenAiCompatibleProvider provider = start(body -> new Reply(200, ok("{\"summary\":\"fine\"}")));
        LlmResponse response = provider.complete(request(true));

        assertEquals("{\"summary\":\"fine\"}", response.text());
        assertEquals("model-a-2026", response.model());
        assertEquals("Bearer " + KEY, authHeader.get());
        JsonNode sent = requests.get(0);
        assertEquals("model-a", sent.path("model").asText());
        assertEquals("system", sent.path("messages").path(0).path("role").asText());
        assertEquals("hello", sent.path("messages").path(1).path("content").asText());
        assertEquals("json_object", sent.path("response_format").path("type").asText());
        assertEquals(500, sent.path("max_tokens").asInt());
    }

    @Test
    void retriesWithoutJsonModeWhenTheEndpointRejectsIt() throws Exception {
        OpenAiCompatibleProvider provider = start(body -> body.has("response_format")
                ? new Reply(400, "{\"error\":{\"message\":\"response_format not supported\"}}")
                : new Reply(200, ok("plain")));
        assertEquals("plain", provider.complete(request(true)).text());
        assertEquals(2, requests.size());
        assertFalse(requests.get(1).has("response_format"));
    }

    @Test
    void mapsAuthenticationErrorsWithoutLeakingTheKeyOrBody() throws Exception {
        OpenAiCompatibleProvider provider = start(body -> new Reply(401, "{\"error\":\"invalid key " + KEY + "\"}"));
        LlmException e = assertThrows(LlmException.class, () -> provider.complete(request(false)));
        assertEquals(LlmException.Kind.AUTHENTICATION, e.kind());
        assertFalse(e.getMessage().contains(KEY), "never echo the key");
        assertFalse(e.getMessage().contains("invalid key"), "never echo the provider body");
    }

    @Test
    void mapsRateLimitsWithRetryAfter() throws Exception {
        OpenAiCompatibleProvider provider = start(body -> new Reply(429, "{}", "12"));
        LlmException e = assertThrows(LlmException.class, () -> provider.complete(request(false)));
        assertEquals(LlmException.Kind.RATE_LIMITED, e.kind());
        assertTrue(e.getMessage().contains("12 seconds"), e.getMessage());
    }

    @Test
    void mapsServerErrorsUnknownModelsAndEmptyAnswers() throws Exception {
        assertEquals(LlmException.Kind.UNAVAILABLE, assertThrows(LlmException.class,
                () -> start(b -> new Reply(503, "{}")).complete(request(false))).kind());
        stop();
        assertEquals(LlmException.Kind.CONFIGURATION, assertThrows(LlmException.class,
                () -> start(b -> new Reply(404, "{}")).complete(request(false))).kind());
        stop();
        assertEquals(LlmException.Kind.BAD_RESPONSE, assertThrows(LlmException.class,
                () -> start(b -> new Reply(200, "{\"choices\":[]}")).complete(request(false))).kind());
        stop();
        assertEquals(LlmException.Kind.BAD_RESPONSE, assertThrows(LlmException.class,
                () -> start(b -> new Reply(200, "not json")).complete(request(false))).kind());
    }

    @Test
    void timesOut() throws Exception {
        OpenAiCompatibleProvider provider = start(body -> {
            try {
                Thread.sleep(3_000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            return new Reply(200, ok("late"));
        });
        assertEquals(LlmException.Kind.TIMEOUT, assertThrows(LlmException.class, () -> provider.complete(request(false))).kind());
    }

    @Test
    void reportsUnreachableEndpoints() {
        OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider("TestAI", URI.create("http://127.0.0.1:1/v1"), null,
                HttpClient.newHttpClient(), Duration.ofSeconds(2));
        assertEquals(LlmException.Kind.UNAVAILABLE, assertThrows(LlmException.class, () -> provider.complete(request(false))).kind());
    }

    @Test
    void requiresAModel() throws Exception {
        OpenAiCompatibleProvider provider = start(body -> new Reply(200, ok("x")));
        LlmRequest noModel = new LlmRequest(" ", List.of(ChatMessage.user("hi")), 0, 10, false);
        assertEquals(LlmException.Kind.CONFIGURATION, assertThrows(LlmException.class, () -> provider.complete(noModel)).kind());
        assertTrue(requests.isEmpty(), "no call without a model");
    }

    @Test
    void listsModelsSorted() throws Exception {
        OpenAiCompatibleProvider provider = start(body -> new Reply(200, ok("x")));
        assertEquals(List.of("model-a", "model-b"), provider.listModels());
        assertEquals("Bearer " + KEY, authHeader.get());
    }

    @Test
    void sendsNoAuthorizationHeaderWithoutAKey() throws Exception {
        start(body -> new Reply(200, ok("x")));
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        new OpenAiCompatibleProvider("Ollama", base, "  ", HttpClient.newHttpClient(), Duration.ofSeconds(2)).complete(request(false));
        assertEquals(null, authHeader.get());
    }

    // ---- tool calling (PR 5b) ----

    @Test
    void sendsToolsAndToolMessagesAndReadsToolCalls() throws IOException {
        OpenAiCompatibleProvider provider = start(body -> new Reply(200, "{\"model\":\"m\",\"choices\":[{\"message\":{"
                + "\"role\":\"assistant\",\"content\":null,\"tool_calls\":[{\"id\":\"call_7\",\"type\":\"function\","
                + "\"function\":{\"name\":\"get_node\",\"arguments\":\"{\\\"nodeId\\\":\\\"n1\\\"}\"}}]}}]}"));
        ToolSpec spec = new ToolSpec("get_node", "details", mapper.createObjectNode().put("type", "object"));
        List<ChatMessage> messages = List.of(ChatMessage.system("sys"), ChatMessage.user("q"),
                ChatMessage.assistantCalls(null, List.of(new ToolCall("call_1", "top_nodes", "{\"by\":\"cost\"}"))),
                ChatMessage.toolResult("call_1", "{\"nodes\":[]}"));

        LlmResponse response = provider.complete(new LlmRequest("model-a", messages, 0.2, 500, false, List.of(spec), "low"));

        assertEquals(null, response.text());
        assertEquals(List.of(new ToolCall("call_7", "get_node", "{\"nodeId\":\"n1\"}")), response.toolCalls());
        JsonNode sent = requests.get(0);
        assertEquals("get_node", sent.path("tools").path(0).path("function").path("name").asText());
        assertEquals("auto", sent.path("tool_choice").asText());
        assertEquals("low", sent.path("reasoning_effort").asText());
        JsonNode assistant = sent.path("messages").path(2);
        assertTrue(assistant.path("content").isNull(), "content: null alongside tool calls, as providers return it");
        assertEquals("top_nodes", assistant.path("tool_calls").path(0).path("function").path("name").asText());
        assertEquals("{\"by\":\"cost\"}", assistant.path("tool_calls").path(0).path("function").path("arguments").asText());
        JsonNode tool = sent.path("messages").path(3);
        assertEquals("tool", tool.path("role").asText());
        assertEquals("call_1", tool.path("tool_call_id").asText());
    }

    @Test
    void retriesWithoutReasoningEffortWhenRejected() throws IOException {
        OpenAiCompatibleProvider provider = start(body -> body.has("reasoning_effort")
                ? new Reply(400, "{}") : new Reply(200, ok("fine")));
        LlmRequest req = new LlmRequest("model-a", List.of(ChatMessage.user("q")), 0.2, 500, false, List.of(), "low");
        assertEquals("fine", provider.complete(req).text());
        assertEquals(2, requests.size());
        assertFalse(requests.get(1).has("reasoning_effort"));
    }

    @Test
    void rateLimitCarriesRetryAfterSeconds() throws IOException {
        OpenAiCompatibleProvider provider = start(body -> new Reply(429, "{}", "7.2"));
        LlmException e = assertThrows(LlmException.class, () -> provider.complete(request(false)));
        assertEquals(LlmException.Kind.RATE_LIMITED, e.kind());
        assertEquals(8, e.retryAfterSeconds());
    }

    @Test
    void requestTooLargeForPerMinuteLimitIsReportedAsRateLimit() throws IOException {
        OpenAiCompatibleProvider provider = start(body -> new Reply(413, "{\"error\":{\"message\":\"secret prompt text\"}}"));
        LlmException e = assertThrows(LlmException.class, () -> provider.complete(request(false)));
        assertEquals(LlmException.Kind.RATE_LIMITED, e.kind());
        assertFalse(e.getMessage().contains("secret prompt text"));
    }

    @Test
    void toolRejectionSaysTheModelMayNotSupportTools() throws IOException {
        OpenAiCompatibleProvider provider = start(body -> new Reply(400, "{}"));
        ToolSpec spec = new ToolSpec("get_node", "details", mapper.createObjectNode().put("type", "object"));
        LlmException e = assertThrows(LlmException.class, () -> provider.complete(
                new LlmRequest("model-a", List.of(ChatMessage.user("q")), 0.2, 500, false, List.of(spec), null)));
        assertEquals(LlmException.Kind.BAD_RESPONSE, e.kind());
        assertTrue(e.getMessage().contains("tool calling"));
    }

    @Test
    void includesTheProvidersErrorCodeButNeverItsMessage() throws IOException {
        OpenAiCompatibleProvider provider = start(body -> new Reply(400, "{\"error\":{\"message\":\"secret prompt text\","
                + "\"type\":\"invalid_request_error\",\"code\":\"tool_use_failed\",\"failed_generation\":\"more secrets\"}}"));
        ToolSpec spec = new ToolSpec("get_node", "details", mapper.createObjectNode().put("type", "object"));
        LlmException e = assertThrows(LlmException.class, () -> provider.complete(
                new LlmRequest("model-a", List.of(ChatMessage.user("q")), 0.2, 500, false, List.of(spec), null)));
        assertTrue(e.getMessage().contains("HTTP 400, tool_use_failed"), e.getMessage());
        assertFalse(e.getMessage().contains("secret"));
        assertFalse(e.getMessage().contains("may not support"), "the code already says what went wrong");
    }
}
