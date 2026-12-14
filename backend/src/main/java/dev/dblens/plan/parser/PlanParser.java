package dev.dblens.plan.parser;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.core.exc.StreamConstraintsException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.dblens.plan.model.Actuals;
import dev.dblens.plan.model.Buffers;
import dev.dblens.plan.model.Estimates;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.ParsedPlan.Capabilities;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.plan.parser.PlanParseException.Reason;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parses PostgreSQL {@code EXPLAIN (FORMAT JSON)} output, with or without ANALYZE, BUFFERS,
 * VERBOSE, SETTINGS and TIMING OFF, into a {@link ParsedPlan}.
 *
 * <p>Accepted inputs: the standard array ({@code [{"Plan": …}]}), a single statement object
 * ({@code {"Plan": …}}), a bare plan node ({@code {"Node Type": …}}) and the same JSON copied from
 * psql's default aligned output. Values missing from the input stay {@code null}; nothing is
 * guessed. Thread-safe and free of framework dependencies.
 */
public final class PlanParser {

    private static final Pattern TEXT_FORMAT_HINT =
            Pattern.compile("(cost=\\d|->\\s+\\w|actual time=|Planning Time:|Seq Scan on )");

    private static final Set<String> MAPPED_KEYS = Set.of(
            "Node Type", "Relation Name", "Schema", "Alias", "Index Name", "Join Type", "Strategy",
            "Parent Relationship", "Subplan Name", "Parallel Aware",
            "Startup Cost", "Total Cost", "Plan Rows", "Plan Width",
            "Actual Startup Time", "Actual Total Time", "Actual Rows", "Actual Loops",
            "Shared Hit Blocks", "Shared Read Blocks", "Shared Dirtied Blocks", "Shared Written Blocks",
            "Local Hit Blocks", "Local Read Blocks", "Local Dirtied Blocks", "Local Written Blocks",
            "Temp Read Blocks", "Temp Written Blocks", "Plans");

    private final ParserLimits limits;
    private final ObjectMapper mapper;

    public PlanParser() {
        this(ParserLimits.DEFAULT);
    }

    public PlanParser(ParserLimits limits) {
        this.limits = limits;
        JsonFactory factory = JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder()
                        .maxNestingDepth(limits.maxJsonDepth())
                        .build())
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        this.mapper = new ObjectMapper(factory)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    /** Parses raw text as pasted by a user. */
    public ParsedPlan parse(String text) {
        if (text == null || text.isBlank()) {
            throw new PlanParseException(Reason.EMPTY_INPUT, "The plan is empty. Paste EXPLAIN (FORMAT JSON) output.");
        }
        if (text.length() > limits.maxChars()) {
            throw new PlanParseException(Reason.TOO_LARGE,
                    "The plan is larger than the " + limits.maxChars() + "-character limit.");
        }
        String json = text.charAt(0) == '﻿' ? text.substring(1) : text;
        if (PsqlOutputCleaner.looksLikePsqlOutput(json)) {
            json = PsqlOutputCleaner.clean(json);
        }
        JsonNode tree;
        try {
            tree = mapper.readTree(json);
        } catch (StreamConstraintsException e) {
            throw new PlanParseException(Reason.TOO_LARGE, "The JSON is nested too deeply to be a plan DBLens can read.");
        } catch (JsonProcessingException e) {
            if (TEXT_FORMAT_HINT.matcher(json).find()) {
                throw new PlanParseException(Reason.NOT_A_PLAN,
                        "This looks like text-format EXPLAIN output. DBLens reads JSON plans: "
                                + "run EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) and paste the result.");
            }
            throw new PlanParseException(Reason.MALFORMED_JSON, "Not valid JSON" + location(e.getLocation())
                    + ": " + e.getOriginalMessage());
        }
        return parse(tree);
    }

    /**
     * Parses an already-decoded JSON value. A JSON string is treated as pasted text, so API clients
     * may send either the plan itself or the raw text the user pasted.
     */
    public ParsedPlan parse(JsonNode input) {
        if (input == null || input.isNull() || input.isMissingNode()) {
            throw new PlanParseException(Reason.EMPTY_INPUT, "The plan is empty. Paste EXPLAIN (FORMAT JSON) output.");
        }
        if (input.isTextual()) {
            return parse(input.textValue());
        }

        JsonNode statement;
        String path;
        if (input.isArray()) {
            if (input.isEmpty()) {
                throw notAPlan("$", "The JSON array is empty.");
            }
            if (input.size() > 1) {
                throw new PlanParseException(Reason.MULTIPLE_PLANS,
                        "The input contains " + input.size() + " plans. Paste the output of one EXPLAIN at a time.", "$");
            }
            statement = input.get(0);
            path = "$[0]";
        } else {
            statement = input;
            path = "$";
        }
        if (!statement.isObject()) {
            throw notAPlan(path, "Expected an object with a \"Plan\" key.");
        }

        Context ctx = new Context();
        if (!statement.has("Plan") && statement.has("Node Type")) {
            PlanNode root = node(statement, path, 0, ctx);
            return new ParsedPlan(root, null, null, null, Map.of(), List.of(), ctx.capabilities());
        }
        JsonNode planNode = statement.get("Plan");
        if (planNode == null) {
            throw notAPlan(path, "Expected EXPLAIN (FORMAT JSON) output: an object with a \"Plan\" key.");
        }
        if (!planNode.isObject()) {
            throw invalid(path + ".Plan", "\"Plan\" must be an object.");
        }

        PlanNode root = node(planNode, path + ".Plan", 0, ctx);
        return new ParsedPlan(
                root,
                number(statement, "Planning Time", path),
                number(statement, "Execution Time", path),
                buffers(objectOrNull(statement, "Planning", path), path + ".Planning"),
                settings(statement, path),
                triggers(statement, path),
                ctx.capabilities());
    }

    private PlanNode node(JsonNode json, String path, int depth, Context ctx) {
        if (!json.isObject()) {
            throw invalid(path, "Each plan node must be an object.");
        }
        if (depth > limits.maxDepth()) {
            throw new PlanParseException(Reason.TOO_LARGE,
                    "The plan is nested more than " + limits.maxDepth() + " levels deep.", path);
        }
        if (++ctx.nodeCount > limits.maxNodes()) {
            throw new PlanParseException(Reason.TOO_LARGE,
                    "The plan has more than " + limits.maxNodes() + " nodes.", path);
        }
        String id = "n" + (ctx.nodeCount - 1);

        String nodeType = text(json, "Node Type", path);
        if (nodeType == null || nodeType.isBlank()) {
            throw invalid(path, "Every plan node needs a \"Node Type\".");
        }

        Estimates estimates = new Estimates(
                number(json, "Startup Cost", path),
                number(json, "Total Cost", path),
                number(json, "Plan Rows", path),
                integer(json, "Plan Width", path));
        Actuals actuals = actuals(json, path);
        Buffers buffers = buffers(json, path);
        ctx.record(estimates, actuals, buffers);

        Map<String, Object> details = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = json.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (!MAPPED_KEYS.contains(field.getKey())) {
                details.put(field.getKey(), mapper.convertValue(field.getValue(), Object.class));
            }
        }

        List<PlanNode> children = new ArrayList<>();
        JsonNode plans = json.get("Plans");
        if (plans != null && !plans.isNull()) {
            if (!plans.isArray()) {
                throw invalid(path + ".Plans", "\"Plans\" must be an array of plan nodes.");
            }
            for (int i = 0; i < plans.size(); i++) {
                children.add(node(plans.get(i), path + ".Plans[" + i + "]", depth + 1, ctx));
            }
        }

        return new PlanNode(
                id,
                depth,
                nodeType,
                text(json, "Relation Name", path),
                text(json, "Schema", path),
                text(json, "Alias", path),
                text(json, "Index Name", path),
                text(json, "Join Type", path),
                text(json, "Strategy", path),
                text(json, "Parent Relationship", path),
                text(json, "Subplan Name", path),
                bool(json, "Parallel Aware", path),
                estimates,
                actuals,
                buffers,
                details,
                children);
    }

    private Actuals actuals(JsonNode json, String path) {
        Double startup = number(json, "Actual Startup Time", path);
        Double total = number(json, "Actual Total Time", path);
        Double rows = number(json, "Actual Rows", path);
        Long loops = whole(json, "Actual Loops", path);
        if (startup == null && total == null && rows == null && loops == null) {
            return null;
        }
        return new Actuals(startup, total, rows, loops);
    }

    private Buffers buffers(JsonNode json, String path) {
        if (json == null) {
            return null;
        }
        Buffers b = new Buffers(
                whole(json, "Shared Hit Blocks", path),
                whole(json, "Shared Read Blocks", path),
                whole(json, "Shared Dirtied Blocks", path),
                whole(json, "Shared Written Blocks", path),
                whole(json, "Local Hit Blocks", path),
                whole(json, "Local Read Blocks", path),
                whole(json, "Local Dirtied Blocks", path),
                whole(json, "Local Written Blocks", path),
                whole(json, "Temp Read Blocks", path),
                whole(json, "Temp Written Blocks", path));
        return b.hasNoValues() ? null : b;
    }

    private Map<String, String> settings(JsonNode statement, String path) {
        JsonNode settings = objectOrNull(statement, "Settings", path);
        if (settings == null) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        settings.fields().forEachRemaining(e -> result.put(e.getKey(),
                e.getValue().isValueNode() ? e.getValue().asText() : e.getValue().toString()));
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> triggers(JsonNode statement, String path) {
        JsonNode triggers = statement.get("Triggers");
        if (triggers == null || triggers.isNull()) {
            return List.of();
        }
        if (!triggers.isArray()) {
            throw invalid(path + ".Triggers", "\"Triggers\" must be an array.");
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (JsonNode t : triggers) {
            if (t.isObject()) {
                result.add(mapper.convertValue(t, Map.class));
            }
        }
        return result;
    }

    // ---- typed field readers: absent or null → null; wrong type → INVALID_FIELD ----

    private static String text(JsonNode json, String key, String path) {
        JsonNode v = json.get(key);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isTextual()) {
            throw invalid(path, "\"" + key + "\" must be a string.");
        }
        return v.textValue();
    }

    private static Boolean bool(JsonNode json, String key, String path) {
        JsonNode v = json.get(key);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isBoolean()) {
            throw invalid(path, "\"" + key + "\" must be true or false.");
        }
        return v.booleanValue();
    }

    private static Double number(JsonNode json, String key, String path) {
        JsonNode v = json.get(key);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isNumber()) {
            throw invalid(path, "\"" + key + "\" must be a number.");
        }
        double d = v.doubleValue();
        if (Double.isNaN(d) || Double.isInfinite(d) || d < 0) {
            throw invalid(path, "\"" + key + "\" must be a finite, non-negative number.");
        }
        return d;
    }

    private static Long whole(JsonNode json, String key, String path) {
        Double d = number(json, key, path);
        if (d == null) {
            return null;
        }
        if (d != Math.rint(d)) {
            throw invalid(path, "\"" + key + "\" must be a whole number.");
        }
        return d.longValue();
    }

    private static Integer integer(JsonNode json, String key, String path) {
        Long l = whole(json, key, path);
        if (l == null) {
            return null;
        }
        if (l > Integer.MAX_VALUE) {
            throw invalid(path, "\"" + key + "\" is too large.");
        }
        return l.intValue();
    }

    private static JsonNode objectOrNull(JsonNode json, String key, String path) {
        JsonNode v = json.get(key);
        if (v == null || v.isNull()) {
            return null;
        }
        if (!v.isObject()) {
            throw invalid(path, "\"" + key + "\" must be an object.");
        }
        return v;
    }

    private static PlanParseException invalid(String path, String message) {
        return new PlanParseException(Reason.INVALID_FIELD, message + " (at " + path + ")", path);
    }

    private static PlanParseException notAPlan(String path, String message) {
        return new PlanParseException(Reason.NOT_A_PLAN, message
                + " Expected the output of EXPLAIN (FORMAT JSON), which looks like [{\"Plan\": {...}}].", path);
    }

    private static String location(JsonLocation loc) {
        if (loc == null || loc.getLineNr() < 0) {
            return "";
        }
        return " at line " + loc.getLineNr() + ", column " + loc.getColumnNr();
    }

    /** Per-parse mutable state. */
    private static final class Context {
        int nodeCount;
        boolean costs;
        boolean actuals;
        boolean timing;
        boolean buffers;

        void record(Estimates e, Actuals a, Buffers b) {
            costs |= e.startupCost() != null || e.totalCost() != null;
            actuals |= a != null && (a.rows() != null || a.loops() != null);
            timing |= a != null && a.totalTimeMs() != null;
            buffers |= b != null;
        }

        Capabilities capabilities() {
            return new Capabilities(costs, actuals, timing, buffers);
        }
    }
}
