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
        HttpResponse<String> response = send(chatBody(request, request.jsonResponse()));
        // Some OpenAI-compatible servers reject response_format; retry once without it.
        if (response.statusCode() == 400 && request.jsonResponse()) {
            response = send(chatBody(request, false));
        }
        check(response);
        try {
            JsonNode root = mapper.readTree(response.body());
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (!content.isTextual() || content.asText().isBlank()) {
                throw new LlmException(Kind.BAD_RESPONSE, name + " returned an empty answer.");
            }
            String model = root.path("model").isTextual() ? root.path("model").asText() : request.model();
            return new LlmResponse(content.asText(), model);
        } catch (IOException e) {
            throw new LlmException(Kind.BAD_RESPONSE, name + " returned a response DBLens could not read.", e);
        }
    }

    @Override
    public List<String> listModels() {
        HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint("models")).timeout(timeout).GET();
        authorize(builder);
        HttpResponse<String> response = execute(builder.build());
        check(response);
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

    private String chatBody(LlmRequest request, boolean jsonMode) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", request.model());
        ArrayNode messages = body.putArray("messages");
        for (ChatMessage m : request.messages()) {
            messages.addObject().put("role", m.role()).put("content", m.content());
        }
        body.put("temperature", request.temperature());
        body.put("max_tokens", request.maxTokens());
        if (jsonMode) {
            body.putObject("response_format").put("type", "json_object");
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
    private void check(HttpResponse<String> response) {
        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            return;
        }
        switch (status) {
            case 401, 403 -> throw new LlmException(Kind.AUTHENTICATION,
                    name + " rejected the API key (HTTP " + status + "). Check the key and that it can use this model.");
            case 404 -> throw new LlmException(Kind.CONFIGURATION,
                    name + " doesn't know this model or endpoint (HTTP 404). Pick a model from its current list.");
            case 429 -> throw new LlmException(Kind.RATE_LIMITED, name + " rate limit reached"
                    + response.headers().firstValue("retry-after").map(s -> "; try again in " + s + " seconds").orElse("")
                    + ".");
            default -> {
                if (status >= 500) {
                    throw new LlmException(Kind.UNAVAILABLE, name + " had a server error (HTTP " + status + "). Try again shortly.");
                }
                throw new LlmException(Kind.BAD_RESPONSE, name + " refused the request (HTTP " + status + ").");
            }
        }
    }

    private URI endpoint(String path) {
        String base = baseUrl.toString().replaceAll("/+$", "");
        return URI.create(base + "/" + path);
    }
}
