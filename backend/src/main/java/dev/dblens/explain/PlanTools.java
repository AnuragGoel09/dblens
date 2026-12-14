package dev.dblens.explain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.NodeStats;
import dev.dblens.explain.llm.ToolSpec;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.recommendation.IndexAdvisor;
import dev.dblens.recommendation.IndexRecommendation;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * Read-only lookups the "Ask the plan" agent can call. Every answer comes from the parsed plan and the
 * deterministic analysis, with names anonymized exactly as in the rest of the context. Nothing here runs
 * SQL or touches a database. Each result's numbers are remembered, so the final answer can be checked
 * against everything the model was shown.
 */
public final class PlanTools {

    static final int MAX_LIST = 15;
    /** Plans this small get every operation listed in the overview, which usually saves a lookup. */
    static final int LIST_ALL_NODES_UP_TO = 25;

    private final ObjectMapper mapper = new ObjectMapper();
    private final ContextBuilder builder = new ContextBuilder();
    private final ParsedPlan plan;
    private final AnalysisResult analysis;
    private final Anonymizer anon;
    private final List<IndexRecommendation> recommendations;
    private final Map<String, PlanNode> byId = new LinkedHashMap<>();
    private final Map<String, PlanNode> parents = new HashMap<>();
    private final Set<Double> numbers = new HashSet<>();

    public PlanTools(ParsedPlan plan, AnalysisResult analysis, Anonymizer anon) {
        this.plan = plan;
        this.analysis = analysis;
        this.anon = anon;
        this.recommendations = new IndexAdvisor().recommend(plan, analysis.findings());
        plan.root().walk(n -> {
            byId.put(n.id(), n);
            n.children().forEach(c -> parents.put(c.id(), n));
        });
    }

    public Anonymizer anonymizer() {
        return anon;
    }

    public Set<String> nodeIds() {
        return Set.copyOf(byId.keySet());
    }

    /** Every number the model has been shown so far (overview and tool results). */
    public Set<Double> numbersSeen() {
        return Set.copyOf(numbers);
    }

    // ---- overview ----

    /** A compact starting context: timings, findings and recommendations by title, and the costliest operations. */
    public JsonNode overview() {
        ObjectNode o = mapper.createObjectNode();
        o.set("statement", builder.statement(plan, byId.size()));
        o.put("rootNodeId", plan.root().id());
        ArrayNode findings = o.putArray("findings");
        for (int i = 0; i < analysis.findings().size(); i++) {
            Finding f = analysis.findings().get(i);
            ObjectNode item = findings.addObject().put("index", i).put("rule", f.ruleId())
                    .put("severity", f.severity().name()).put("title", anon.text(f.title()));
            ArrayNode ids = item.putArray("nodeIds");
            f.nodeIds().forEach(ids::add);
        }
        ArrayNode recs = o.putArray("indexRecommendations");
        for (int i = 0; i < recommendations.size(); i++) {
            IndexRecommendation r = recommendations.get(i);
            ObjectNode item = recs.addObject().put("index", i).put("table", anon.relation(r.relation()));
            ArrayNode cols = item.putArray("columns");
            r.columns().forEach(c -> cols.add(anon.column(c)));
            ArrayNode ids = item.putArray("nodeIds");
            r.nodeIds().forEach(ids::add);
        }
        boolean all = byId.size() <= LIST_ALL_NODES_UP_TO;
        o.put(all ? "operations" : "costliestOperations", all ? "every operation, in plan order" : "top 10 by self time");
        ArrayNode nodes = o.putArray("nodes");
        List<PlanNode> list = all ? new ArrayList<>(byId.values()) : top(this::selfMs, 10);
        list.forEach(n -> nodes.add(summary(n)));
        remember(o);
        return o;
    }

    // ---- tools ----

    /** The tools' descriptions and argument schemas: fixed text, identical for every plan. */
    public static final List<ToolSpec> SPECS = buildSpecs();

    public List<ToolSpec> specs() {
        return SPECS;
    }

    private static List<ToolSpec> buildSpecs() {
        return List.of(
                new ToolSpec("get_node", "Full details of one operation: estimated and actual rows, loops, timings, buffers, "
                        + "conditions (Filter, Index Cond, Hash Cond...), sort/hash details, parent and child ids, findings on it.",
                        schema("{\"nodeId\":{\"type\":\"string\",\"description\":\"e.g. n3\"}}", "nodeId")),
                new ToolSpec("find_nodes", "Operations matching a node type (e.g. 'Seq Scan', 'Nested Loop', 'Sort') and/or a "
                        + "table, as short summaries.",
                        schema("{\"type\":{\"type\":\"string\"},\"table\":{\"type\":\"string\"}}")),
                new ToolSpec("top_nodes", "The operations that rank highest by one measure: self_time (time in the operation "
                        + "itself), misestimate (actual vs estimated rows), disk_reads (shared blocks read) or cost.",
                        schema("{\"by\":{\"type\":\"string\",\"enum\":[\"self_time\",\"misestimate\",\"disk_reads\",\"cost\"]},"
                                + "\"limit\":{\"type\":\"integer\"}}", "by")),
                new ToolSpec("get_finding", "One rule-based finding with its full explanation, evidence and limitations.",
                        schema("{\"index\":{\"type\":\"integer\"}}", "index")),
                new ToolSpec("get_index_recommendations", "DBLens's index recommendations with SQL, rationale, trade-offs "
                        + "and caveats.", schema("{}")));
    }

    /** A tool's result as JSON text, or a JSON error the model can recover from. Never throws for bad input. */
    public String call(String name, String argumentsJson) {
        JsonNode args;
        try {
            args = argumentsJson == null || argumentsJson.isBlank() ? mapper.createObjectNode() : mapper.readTree(argumentsJson);
        } catch (Exception e) {
            return error("Arguments must be a JSON object.");
        }
        if (!args.isObject()) {
            return error("Arguments must be a JSON object.");
        }
        JsonNode result = switch (name == null ? "" : name) {
            case "get_node" -> getNode(args.path("nodeId").asText(""));
            case "find_nodes" -> findNodes(text(args, "type"), text(args, "table"));
            case "top_nodes" -> topNodes(args.path("by").asText("self_time"), args.path("limit").asInt(5));
            case "get_finding" -> getFinding(args.path("index").isNumber() ? args.path("index").asInt() : -1);
            case "get_index_recommendations" -> getRecommendations();
            default -> errorNode("Unknown tool " + name + ".");
        };
        remember(result);
        return result.toString();
    }

    /** A short, human-readable description of a call with real names, for showing which lookups the AI made. */
    public String describe(String name, String argumentsJson) {
        try {
            JsonNode args = mapper.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
            List<String> parts = new ArrayList<>();
            args.fields().forEachRemaining(e -> parts.add(e.getValue().isTextual()
                    ? anon.restore(e.getValue().asText()) : e.getValue().toString()));
            String label = switch (name) {
                case "get_node" -> "Looked at operation";
                case "find_nodes" -> "Searched operations";
                case "top_nodes" -> "Ranked operations by";
                case "get_finding" -> "Read finding";
                case "get_index_recommendations" -> "Read index recommendations";
                default -> name;
            };
            return parts.isEmpty() ? label : label + " " + String.join(", ", parts);
        } catch (Exception e) {
            return name;
        }
    }

    private JsonNode getNode(String id) {
        PlanNode n = byId.get(id.strip());
        if (n == null) {
            return errorNode("No operation " + id + ". Ids look like n1, n2...");
        }
        ObjectNode o = builder.node(n, parents.get(n.id()), analysis.nodeStats().get(n.id()), anon);
        ArrayNode children = o.putArray("childIds");
        n.children().forEach(c -> children.add(c.id()));
        ArrayNode findings = o.putArray("findingIndexes");
        for (int i = 0; i < analysis.findings().size(); i++) {
            if (analysis.findings().get(i).nodeIds().contains(n.id())) {
                findings.add(i);
            }
        }
        return o;
    }

    private JsonNode findNodes(String type, String table) {
        if (type == null && table == null) {
            return errorNode("Give a type, a table, or both.");
        }
        String t = type == null ? null : type.toLowerCase(Locale.ROOT);
        String rel = table == null ? null : table.strip().toLowerCase(Locale.ROOT);
        ArrayNode out = mapper.createArrayNode();
        int matched = 0;
        for (PlanNode n : byId.values()) {
            boolean typeOk = t == null || n.nodeType().toLowerCase(Locale.ROOT).contains(t);
            String nodeRel = anon.relation(n.relationName());
            boolean relOk = rel == null || (nodeRel != null && nodeRel.toLowerCase(Locale.ROOT).equals(rel));
            if (typeOk && relOk && matched++ < MAX_LIST) {
                out.add(summary(n));
            }
        }
        ObjectNode o = mapper.createObjectNode();
        o.put("matches", matched);
        o.set("nodes", out);
        return o;
    }

    private JsonNode topNodes(String by, int limit) {
        int n = Math.max(1, Math.min(limit, MAX_LIST));
        ToDoubleFunction<PlanNode> key = switch (by) {
            case "self_time" -> this::selfMs;
            case "misestimate" -> this::misestimate;
            case "disk_reads" -> node -> node.buffers() != null && node.buffers().sharedRead() != null ? node.buffers().sharedRead() : -1;
            case "cost" -> node -> node.estimates().totalCost() != null ? node.estimates().totalCost() : -1;
            default -> null;
        };
        if (key == null) {
            return errorNode("'by' must be self_time, misestimate, disk_reads or cost.");
        }
        ObjectNode o = mapper.createObjectNode();
        o.put("by", by);
        ArrayNode out = o.putArray("nodes");
        top(key, n).forEach(node -> out.add(summary(node)));
        if (out.isEmpty()) {
            o.put("note", "This plan has no values for " + by + ".");
        }
        return o;
    }

    private JsonNode getFinding(int index) {
        if (index < 0 || index >= analysis.findings().size()) {
            return errorNode("No finding " + index + ". There are " + analysis.findings().size() + ".");
        }
        ObjectNode o = builder.finding(analysis.findings().get(index), index, anon);
        o.put("suggestedInvestigation", anon.text(analysis.findings().get(index).suggestedInvestigation()));
        return o;
    }

    private JsonNode getRecommendations() {
        ArrayNode out = mapper.createArrayNode();
        for (int i = 0; i < recommendations.size(); i++) {
            out.add(builder.recommendation(recommendations.get(i), i, anon));
        }
        ObjectNode o = mapper.createObjectNode();
        o.set("recommendations", out);
        if (out.isEmpty()) {
            o.put("note", "DBLens has no index recommendations for this plan.");
        }
        return o;
    }

    // ---- helpers ----

    private ObjectNode summary(PlanNode n) {
        ObjectNode o = mapper.createObjectNode();
        o.put("id", n.id());
        o.put("type", n.nodeType());
        if (n.relationName() != null) {
            o.put("table", anon.relation(n.relationName()));
        }
        if (parents.get(n.id()) != null) {
            o.put("parentId", parents.get(n.id()).id());
        }
        ContextBuilder.putNumber(o, "estimatedRows", n.estimates().planRows(), 2);
        ContextBuilder.putNumber(o, "totalCost", n.estimates().totalCost(), 2);
        if (n.actuals() != null) {
            ContextBuilder.putNumber(o, "actualRowsTotal", n.actuals().totalRows(), 2);
            if (n.actuals().loops() != null) {
                o.put("loops", n.actuals().loops());
            }
        }
        NodeStats s = analysis.nodeStats().get(n.id());
        if (s != null && s.selfTimeMs() != null) {
            ContextBuilder.putNumber(o, "selfMs", s.selfTimeMs(), 3);
            if (s.selfTimeShare() != null) {
                ContextBuilder.putNumber(o, "selfSharePercent", s.selfTimeShare() * 100, 1);
            }
        }
        double factor = misestimate(n);
        if (factor >= 2) { // only worth mentioning when the estimate is clearly off
            ContextBuilder.putNumber(o, "rowMisestimateFactor", factor, 1);
        }
        if (n.buffers() != null && n.buffers().sharedRead() != null) {
            o.put("sharedRead", n.buffers().sharedRead());
        }
        return o;
    }

    private double selfMs(PlanNode n) {
        NodeStats s = analysis.nodeStats().get(n.id());
        return s != null && s.selfTimeMs() != null ? s.selfTimeMs() : -1;
    }

    /** How many times larger the bigger of actual and estimated rows per loop is; -1 if not measurable. */
    private double misestimate(PlanNode n) {
        Double est = n.estimates().planRows();
        Double act = n.actuals() == null ? null : n.actuals().rows();
        if (est == null || act == null) {
            return -1;
        }
        double e = Math.max(est, 1);
        double a = Math.max(act, 1);
        return Math.max(e, a) / Math.min(e, a);
    }

    private List<PlanNode> top(ToDoubleFunction<PlanNode> key, int limit) {
        return byId.values().stream().filter(n -> key.applyAsDouble(n) >= 0)
                .sorted(Comparator.comparingDouble(key).reversed()).limit(limit).toList();
    }

    private void remember(JsonNode node) {
        numbers.addAll(ContextBuilder.collectNumbers(node));
    }

    private static JsonNode schema(String properties, String... required) {
        try {
            ObjectMapper m = new ObjectMapper();
            ObjectNode s = m.createObjectNode();
            s.put("type", "object");
            s.set("properties", m.readTree(properties));
            ArrayNode req = s.putArray("required");
            for (String r : required) {
                req.add(r);
            }
            return s;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String text(JsonNode args, String key) {
        JsonNode v = args.path(key);
        return v.isTextual() && !v.asText().isBlank() ? v.asText().strip() : null;
    }

    private ObjectNode errorNode(String message) {
        return mapper.createObjectNode().put("error", message);
    }

    private String error(String message) {
        return errorNode(message).toString();
    }
}
