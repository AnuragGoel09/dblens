package dev.dblens.explain;

import dev.dblens.explain.llm.LlmProvider;
import dev.dblens.explain.llm.LlmRequest;
import dev.dblens.explain.llm.LlmResponse;
import dev.dblens.explain.llm.ToolCall;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Function;

/** A fake model that plays back scripted replies in order and records every request. */
final class ScriptedProvider implements LlmProvider {

    final List<LlmRequest> requests = new ArrayList<>();
    private final Deque<Function<LlmRequest, LlmResponse>> script = new ArrayDeque<>();

    ScriptedProvider then(Function<LlmRequest, LlmResponse> step) {
        script.add(step);
        return this;
    }

    ScriptedProvider answer(String text) {
        return then(r -> new LlmResponse(text, "fake-1"));
    }

    ScriptedProvider call(String id, String name, String args) {
        return then(r -> new LlmResponse(null, "fake-1", List.of(new ToolCall(id, name, args))));
    }

    @Override
    public String name() {
        return "Fake";
    }

    @Override
    public LlmResponse complete(LlmRequest request) {
        requests.add(request);
        if (script.isEmpty()) {
            throw new AssertionError("Unexpected extra model call");
        }
        return script.poll().apply(request);
    }

    @Override
    public List<String> listModels() {
        return List.of("fake-1");
    }
}
