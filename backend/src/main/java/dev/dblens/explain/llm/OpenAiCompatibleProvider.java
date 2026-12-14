package dev.dblens.explain.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.dblens.explain.llm.LlmException.Kind;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Client for OpenAI-compatible chat-completions APIs (OpenAI, Groq, Gemini's compatibility endpoint,
 * Ollama, and others). Uses the JDK HTTP client, so no SDK dependency.
 *
 * <p>The API key is only ever placed in the Authorization header. It is never logged, never included in
 * exception messages and never sent anywhere but the configured endpoint.
 */
public final class OpenAiCompatibleProvider implements LlmProvider {

    private static final int MAX_RESPONSE_CHARS = 200_000;

    private final String name;
    private final URI baseUrl;
    private final String apiKey;
    private final HttpClient http;
    private final Duration timeout;
    private final ObjectMapper mapper = new ObjectMapper();

    public OpenAiCompatibleProvider(String name, URI baseUrl, String apiKey, HttpClient http, Duration timeout) {
        this.name = name;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey.strip();
        this.http = http;
        this.timeout = timeout;
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        if (request.model() == null || request.model().isBlank()) {
            throw new LlmException(Kind.CONFIGURATION, "Choose a model for " + name + ".");
        }
        HttpResponse<String> response = send(chatBody(request, true));
        // Some OpenAI-compatible servers reject response_format or reasoning_effort; retry once without them.
        if (response.statusCode() == 400 && (request.jsonResponse() || request.reasoningEffort() != null)) {
            response = send(chatBody(request, false));
        }
        check(response, !request.tools().isEmpty());
        try {
            JsonNode root = mapper.readTree(response.body());
            JsonNode message = root.path("choices").path(0).path("message");
            List<ToolCall> calls = new ArrayList<>();
            for (JsonNode call : message.path("tool_calls")) {
                JsonNode fn = call.path("function");
                if (fn.path("name").isTextual()) {
                    JsonNode args = fn.path("arguments");
                    calls.add(new ToolCall(call.path("id").asText("call_" + calls.size()), fn.path("name").asText(),
                            args.isTextual() ? args.asText() : args.isMissingNode() ? "{}" : args.toString()));
                }
            }
            JsonNode content = message.path("content");
            String text = content.isTextual() && !content.asText().isBlank() ? content.asText() : null;
            if (text == null && calls.isEmpty()) {
                throw new LlmException(Kind.BAD_RESPONSE, name + " returned an empty answer.");
            }
            String model = root.path("model").isTextual() ? root.path("model").asText() : request.model();
            return new LlmResponse(text, model, calls);
        } catch (IOException e) {
            throw new LlmException(Kind.BAD_RESPONSE, name + " returned a response DBLens could not read.", e);
        }
    }

    @Override
    public List<String> listModels() {
        HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint("models")).timeout(timeout).GET();
        authorize(builder);
        HttpResponse<String> response = execute(builder.build());
        check(response, false);
        try {
            List<String> ids = new ArrayList<>();
            for (JsonNode model : mapper.readTree(response.body()).path("data")) {
                if (model.path("id").isTextual()) {
                    ids.add(model.path("id").asText());
                }
            }
            ids.sort(String::compareTo);
            return ids;
        } catch (IOException e) {
            throw new LlmException(Kind.BAD_RESPONSE, name + " returned a model list DBLens could not read.", e);
        }
    }

    private String chatBody(LlmRequest request, boolean optionalParams) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", request.model());
        ArrayNode messages = body.putArray("messages");
        for (ChatMessage m : request.messages()) {
            ObjectNode msg = messages.addObject().put("role", m.role());
            if (m.content() != null) {
                msg.put("content", m.content());
            } else if (!m.toolCalls().isEmpty()) {
                msg.putNull("content"); // echo the assistant's tool-call turn as providers return it
            } else {
                msg.put("content", "");
            }
            if (!m.toolCalls().isEmpty()) {
                ArrayNode calls = msg.putArray("tool_calls");
                for (ToolCall c : m.toolCalls()) {
                    ObjectNode call = calls.addObject().put("id", c.id()).put("type", "function");
                    call.putObject("function").put("name", c.name()).put("arguments", c.arguments());
                }
            }
            if (m.toolCallId() != null) {
                msg.put("tool_call_id", m.toolCallId());
            }
        }
        body.put("temperature", request.temperature());
        body.put("max_tokens", request.maxTokens());
        if (!request.tools().isEmpty()) {
            ArrayNode tools = body.putArray("tools");
            for (ToolSpec t : request.tools()) {
                ObjectNode fn = tools.addObject().put("type", "function").putObject("function");
                fn.put("name", t.name()).put("description", t.description());
                fn.set("parameters", t.parameters());
            }
            body.put("tool_choice", "auto");
        }
        if (optionalParams && request.jsonResponse()) {
            body.putObject("response_format").put("type", "json_object");
        }
        if (optionalParams && request.reasoningEffort() != null) {
            body.put("reasoning_effort", request.reasoningEffort());
        }
        return body.toString();
    }

    private HttpResponse<String> send(String json) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint("chat/completions"))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        authorize(builder);
        return execute(builder.build());
    }

    private void authorize(HttpRequest.Builder builder) {
        if (apiKey != null) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
    }

    private HttpResponse<String> execute(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.body() != null && response.body().length() > MAX_RESPONSE_CHARS) {
                throw new LlmException(Kind.BAD_RESPONSE, name + " returned an unexpectedly large response.");
            }
            return response;
        } catch (HttpTimeoutException e) {
            throw new LlmException(Kind.TIMEOUT, name + " didn't answer within " + timeout.toSeconds() + " seconds.", e);
        } catch (ConnectException e) {
            throw new LlmException(Kind.UNAVAILABLE, "Couldn't connect to " + name + " at " + baseUrl.getHost() + ".", e);
        } catch (IOException e) {
            throw new LlmException(Kind.UNAVAILABLE, "The connection to " + name + " failed.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException(Kind.UNAVAILABLE, "The request to " + name + " was interrupted.", e);
        }
    }

    /** Maps HTTP errors to user-facing messages. The provider's body is not echoed (it may contain request data). */
    private void check(HttpResponse<String> response, boolean usedTools) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return;
        }
        switch (status) {
            case 401, 403 -> throw new LlmException(Kind.AUTHENTICATION,
                    name + " rejected the API key (HTTP " + status + "). Check the key and that it can use this model.");
            case 404 -> throw new LlmException(Kind.CONFIGURATION,
                    name + " doesn't know this model or endpoint (HTTP 404). Pick a model from its current list.");
            case 413 -> throw new LlmException(Kind.RATE_LIMITED, name
                    + " says the request is too large for its per-minute limit (HTTP 413). Try a smaller plan or another model.");
            case 429 -> {
                Integer wait = response.headers().firstValue("retry-after").map(OpenAiCompatibleProvider::seconds).orElse(null);
                throw new LlmException(Kind.RATE_LIMITED, name + " rate limit reached"
                        + (wait != null ? "; try again in " + wait + " seconds" : "") + ".", wait);
            }
            default -> {
                if (status >= 500) {
                    throw new LlmException(Kind.UNAVAILABLE, name + " had a server error (HTTP " + status + "). Try again shortly.");
                }
                String code = errorCode(response.body());
                throw new LlmException(Kind.BAD_RESPONSE, name + " refused the request (HTTP " + status
                        + (code != null ? ", " + code : "") + ")"
                        + (usedTools && status == 400 && code == null ? ". The model may not support tool calling." : "."));
            }
        }
    }

    /**
     * The provider's machine-readable error code (e.g. "tool_use_failed"), if it gave one. Only a short
     * identifier is kept; the message and any echoed generation are never surfaced, as they can contain
     * prompt data.
     */
    private String errorCode(String body) {
        try {
            JsonNode error = mapper.readTree(body == null ? "" : body).path("error");
            for (String field : List.of("code", "type")) {
                String v = error.path(field).asText("");
                if (v.matches("[a-z_]{3,40}")) {
                    return v;
                }
            }
        } catch (IOException | RuntimeException e) {
            // not JSON: no code
        }
        return null;
    }

    private static Integer seconds(String header) {
        try {
            return (int) Math.ceil(Double.parseDouble(header.strip()));
        } catch (NumberFormatException e) {
            return null; // an HTTP date; not worth parsing
        }
    }

    private URI endpoint(String path) {
        String base = baseUrl.toString().replaceAll("/+$", "");
        return URI.create(base + "/" + path);
    }
}
