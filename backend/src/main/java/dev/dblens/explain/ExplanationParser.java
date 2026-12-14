package dev.dblens.explain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads the model's JSON answer. Models sometimes wrap JSON in code fences or add a sentence around it,
 * so the outermost object is extracted. Lengths and counts are capped so a runaway answer can't flood
 * the UI. Returns empty if no usable JSON is found; the caller then shows the raw text, unverified.
 */
final class ExplanationParser {

    static final int MAX_TEXT = 1_200;
    static final int MAX_ITEMS = 8;

    record Item(String text, List<String> nodeIds) {}

    record Parsed(String summary, List<Item> facts, List<Item> hypotheses, List<String> nextSteps) {}

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ExplanationParser() {}

    static Optional<Parsed> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return Optional.empty();
        }
        try {
            JsonNode root = MAPPER.readTree(raw.substring(start, end + 1));
            if (!root.isObject()) {
                return Optional.empty();
            }
            String summary = text(root.path("summary"));
            List<Item> facts = items(root.path("facts"));
            List<Item> hypotheses = items(root.path("hypotheses"));
            List<String> nextSteps = new ArrayList<>();
            for (JsonNode s : root.path("nextSteps")) {
                String t = s.isTextual() ? text(s) : text(s.path("text"));
                if (t != null && nextSteps.size() < MAX_ITEMS) {
                    nextSteps.add(t);
                }
            }
            if (summary == null && facts.isEmpty() && hypotheses.isEmpty() && nextSteps.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(new Parsed(summary == null ? "" : summary, facts, hypotheses, nextSteps));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private static List<Item> items(JsonNode array) {
        List<Item> items = new ArrayList<>();
        if (!array.isArray()) {
            return items;
        }
        for (JsonNode item : array) {
            if (items.size() >= MAX_ITEMS) {
                break;
            }
            String text = item.isTextual() ? text(item) : text(item.path("text"));
            if (text == null) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            for (JsonNode id : item.path("nodeIds")) {
                if (id.isTextual() && ids.size() < 10) {
                    ids.add(id.asText().strip());
                }
            }
            items.add(new Item(text, ids));
        }
        return items;
    }

    private static String text(JsonNode node) {
        if (!node.isTextual() || node.asText().isBlank()) {
            return null;
        }
        String t = node.asText().strip();
        return t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) + "…" : t;
    }
}
