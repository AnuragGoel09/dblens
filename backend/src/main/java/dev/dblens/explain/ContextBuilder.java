package dev.dblens.explain;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.Evidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.NodeStats;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.recommendation.IndexAdvisor;
import dev.dblens.recommendation.IndexRecommendation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the JSON context given to the model: the relevant plan nodes with their measured values, and
 * the deterministic findings. Everything the model may cite comes from here; the same object provides
 * the set of numbers the answer is checked against.
 */
public final class ContextBuilder {

    /** Plans with more nodes than this are trimmed to the nodes that matter for the question. */
    static final int MAX_NODES = 150;

    /** PostgreSQL detail keys worth giving the model; others (e.g. Output column lists) are left out. */
    static final List<String> DETAIL_KEYS = List.of(
            "Filter", "Rows Removed by Filter", "Index Cond", "Recheck Cond", "Rows Removed by Index Recheck",
            "Hash Cond", "Merge Cond", "Join Filter", "Rows Removed by Join Filter", "One-Time Filter",
            "Sort Key", "Sort Method", "Sort Space Used", "Sort Space Type", "Presorted Key", "Group Key",
            "Partial Mode", "HashAgg Batches", "Disk Usage", "Peak Memory Usage", "Hash Buckets", "Hash Batches",
            "Original Hash Batches", "Heap Fetches", "Exact Heap Blocks", "Lossy Heap Blocks", "Workers Planned",
            "Workers Launched", "Scan Direction", "Cache Key", "Cache Hits", "Cache Misses", "Cache Evictions",
            "CTE Name", "Inner Unique");

    /** Settings that affect plans and contain no identifiers. */
    static final Set<String> SETTINGS = Set.of("work_mem", "hash_mem_multiplier", "random_page_cost", "seq_page_cost",
            "effective_cache_size", "jit", "max_parallel_workers_per_gather", "enable_seqscan", "enable_indexscan",
            "enable_bitmapscan", "enable_nestloop", "enable_hashjoin", "enable_mergejoin", "enable_hashagg",
            "enable_sort", "default_statistics_target");

    private final ObjectMapper mapper = new ObjectMapper();

    public ExplanationContext build(ParsedPlan plan, AnalysisResult analysis, ExplanationScope scope, boolean anonymize) {
        Anonymizer anon = anonymize ? Anonymizer.forPlan(plan.root()) : Anonymizer.disabled();
        Map<String, PlanNode> byId = new HashMap<>();
        Map<String, PlanNode> parents = new HashMap<>();
        index(plan.root(), null, byId, parents);

        // Same deterministic algorithm as the API, so indexes match what the user sees.
        List<IndexRecommendation> recommendations = new IndexAdvisor().recommend(plan, analysis.findings());
        IndexRecommendation recommendation = selectRecommendation(recommendations, scope);
        List<Finding> findings = recommendation != null
                ? analysis.findings().stream().filter(f -> recommendation.basedOn().contains(f.ruleId())
                        && f.nodeIds().stream().anyMatch(recommendation.nodeIds()::contains)).toList()
                : selectFindings(analysis.findings(), scope, byId);
        Set<String> nodeIds = selectNodes(plan.root(), analysis, scope, findings, byId, parents, recommendation);

        ObjectNode root = mapper.createObjectNode();
        root.set("statement", statement(plan, byId.size()));

        ArrayNode nodes = root.putArray("nodes");
        plan.root().walk(n -> {
            if (nodeIds.contains(n.id())) {
                nodes.add(node(n, parents.get(n.id()), analysis.nodeStats().get(n.id()), anon));
            }
        });
        if (nodeIds.size() < byId.size()) {
            root.put("omittedNodes", byId.size() - nodeIds.size());
        }

        ArrayNode findingsJson = root.putArray("findings");
        for (Finding f : findings) {
            findingsJson.add(finding(f, analysis.findings().indexOf(f), anon));
        }
        if (recommendation != null) {
            root.set("indexRecommendation", recommendation(recommendation, scope.recommendationIndex(), anon));
        }

        return new ExplanationContext(root, anon, Set.copyOf(byId.keySet()), collectNumbers(root));
    }

    // ---- selection ----

    private static IndexRecommendation selectRecommendation(List<IndexRecommendation> all, ExplanationScope scope) {
        if (scope.kind() != ExplanationScope.Kind.RECOMMENDATION) {
            return null;
        }
        Integer i = scope.recommendationIndex();
        if (i == null || i < 0 || i >= all.size()) {
            throw new IllegalArgumentException("Unknown index recommendation: " + i);
        }
        return all.get(i);
    }

    private static List<Finding> selectFindings(List<Finding> all, ExplanationScope scope, Map<String, PlanNode> byId) {
        return switch (scope.kind()) {
            case PLAN -> all;
            case NODE -> {
                if (scope.nodeId() == null || !byId.containsKey(scope.nodeId())) {
                    throw new IllegalArgumentException("Unknown plan node: " + scope.nodeId());
                }
                yield all.stream().filter(f -> f.nodeIds().contains(scope.nodeId())).toList();
            }
            case FINDING -> {
                Integer i = scope.findingIndex();
                if (i == null || i < 0 || i >= all.size()) {
                    throw new IllegalArgumentException("Unknown finding: " + i);
                }
                yield List.of(all.get(i));
            }
            case RECOMMENDATION -> List.of(); // chosen with the recommendation in build()
        };
    }

    private static Set<String> selectNodes(PlanNode root, AnalysisResult analysis, ExplanationScope scope,
                                           List<Finding> findings, Map<String, PlanNode> byId, Map<String, PlanNode> parents,
                                           IndexRecommendation recommendation) {
        Set<String> focus = new LinkedHashSet<>();
        switch (scope.kind()) {
            case NODE -> focus.add(scope.nodeId());
            case FINDING -> findings.forEach(f -> focus.addAll(f.nodeIds()));
            case RECOMMENDATION -> focus.addAll(recommendation.nodeIds());
            case PLAN -> {
                if (byId.size() <= MAX_NODES) {
                    return byId.keySet();
                }
                findings.forEach(f -> focus.addAll(f.nodeIds()));
                byId.values().stream()
                        .filter(n -> analysis.nodeStats().get(n.id()) != null && analysis.nodeStats().get(n.id()).inclusiveTimeMs() != null)
                        .sorted(Comparator.comparingDouble((PlanNode n) -> analysis.nodeStats().get(n.id()).inclusiveTimeMs()).reversed())
                        .limit(30)
                        .forEach(n -> focus.add(n.id()));
                focus.add(root.id());
            }
        }
        Set<String> selected = new LinkedHashSet<>();
        for (String id : focus) {
            for (PlanNode p = byId.get(id); p != null; p = parents.get(p.id())) {
                selected.add(p.id()); // the node and its ancestors, for context
            }
            if (scope.kind() != ExplanationScope.Kind.PLAN && byId.get(id) != null) {
                byId.get(id).children().forEach(c -> selected.add(c.id())); // and its inputs
            }
        }
        return selected.size() > MAX_NODES ? new LinkedHashSet<>(new ArrayList<>(selected).subList(0, MAX_NODES)) : selected;
    }

    private static void index(PlanNode node, PlanNode parent, Map<String, PlanNode> byId, Map<String, PlanNode> parents) {
        byId.put(node.id(), node);
        if (parent != null) {
            parents.put(node.id(), parent);
        }
        node.children().forEach(c -> index(c, node, byId, parents));
    }

    // ---- serialization ----

    /** Plan-wide values: timings, what EXPLAIN captured, and plan-relevant settings (no identifiers). */
    ObjectNode statement(ParsedPlan plan, int operationCount) {
        ObjectNode statement = mapper.createObjectNode();
        putNumber(statement, "planningTimeMs", plan.planningTimeMs(), 3);
        putNumber(statement, "executionTimeMs", plan.executionTimeMs(), 3);
        statement.put("operationCount", operationCount);
        ObjectNode captured = statement.putObject("captured");
        captured.put("costs", plan.capabilities().costs());
        captured.put("analyze", plan.capabilities().actuals());
        captured.put("timing", plan.capabilities().timing());
        captured.put("buffers", plan.capabilities().buffers());
        ObjectNode settings = mapper.createObjectNode();
        plan.settings().forEach((k, v) -> {
            if (SETTINGS.contains(k)) {
                settings.put(k, v);
            }
        });
        if (!settings.isEmpty()) {
            statement.set("settings", settings);
        }
        return statement;
    }

    ObjectNode node(PlanNode n, PlanNode parent, NodeStats stats, Anonymizer anon) {
        ObjectNode o = mapper.createObjectNode();
        o.put("id", n.id());
        if (parent != null) {
            o.put("parentId", parent.id());
        }
        o.put("type", n.nodeType());
        putText(o, "relation", anon.relation(n.relationName()));
        putText(o, "schema", anon.schema(n.schema()));
        if (n.alias() != null && !n.alias().equals(n.relationName())) {
            putText(o, "alias", anon.alias(n.alias()));
        }
        putText(o, "index", anon.index(n.indexName()));
        putText(o, "joinType", n.joinType());
        putText(o, "strategy", n.strategy());
        putText(o, "relationship", n.parentRelationship());
        putText(o, "subplan", n.subplanName());
        if (Boolean.TRUE.equals(n.parallelAware())) {
            o.put("parallel", true);
        }

        ObjectNode est = mapper.createObjectNode();
        putNumber(est, "startupCost", n.estimates().startupCost(), 2);
        putNumber(est, "totalCost", n.estimates().totalCost(), 2);
        putNumber(est, "rows", n.estimates().planRows(), 2);
        if (!est.isEmpty()) {
            o.set("estimated", est);
        }

        if (n.actuals() != null) {
            ObjectNode act = o.putObject("actual");
            putNumber(act, "rowsPerLoop", n.actuals().rows(), 2);
            if (n.actuals().loops() != null) {
                act.put("loops", n.actuals().loops());
            }
            putNumber(act, "rowsTotal", n.actuals().totalRows(), 2);
            putNumber(act, "startupMsPerLoop", n.actuals().startupTimeMs(), 3);
            putNumber(act, "totalMsPerLoop", n.actuals().totalTimeMs(), 3);
        }
        if (stats != null && stats.inclusiveTimeMs() != null) {
            ObjectNode time = o.putObject("time");
            putNumber(time, "inclusiveMs", stats.inclusiveTimeMs(), 3);
            putNumber(time, "selfMs", stats.selfTimeMs(), 3);
            if (stats.selfTimeShare() != null) {
                putNumber(time, "selfSharePercent", stats.selfTimeShare() * 100, 1);
            }
            time.put("precise", stats.timingPrecise());
        }
        if (n.buffers() != null) {
            ObjectNode b = o.putObject("buffers");
            putLong(b, "sharedHit", n.buffers().sharedHit());
            putLong(b, "sharedRead", n.buffers().sharedRead());
            putLong(b, "tempRead", n.buffers().tempRead());
            putLong(b, "tempWritten", n.buffers().tempWritten());
        }

        ObjectNode details = mapper.createObjectNode();
        for (String key : DETAIL_KEYS) {
            Object v = n.details().get(key);
            if (v == null) {
                continue;
            }
            if (v instanceof String s) {
                details.put(key, Anonymizer.CONDITION_KEYS.contains(key) ? anon.condition(s) : key.equals("CTE Name") ? anon.text(s) : s);
            } else if (v instanceof List<?> list) {
                ArrayNode arr = details.putArray(key);
                list.forEach(item -> arr.add(item instanceof String s ? anon.condition(s) : String.valueOf(item)));
            } else {
                details.set(key, mapper.valueToTree(v));
            }
        }
        if (!details.isEmpty()) {
            o.set("details", details);
        }
        return o;
    }

    ObjectNode finding(Finding f, int index, Anonymizer anon) {
        ObjectNode o = mapper.createObjectNode();
        o.put("index", index);
        o.put("rule", f.ruleId());
        o.put("severity", f.severity().name());
        o.put("confidence", f.confidence().name());
        o.put("title", anon.text(f.title()));
        o.put("explanation", anon.text(f.explanation()));
        ArrayNode nodes = o.putArray("nodeIds");
        f.nodeIds().forEach(nodes::add);
        ArrayNode ev = o.putArray("evidence");
        for (Evidence e : f.evidence()) {
            ObjectNode item = ev.addObject();
            if (e.nodeId() != null) {
                item.put("nodeId", e.nodeId());
            }
            item.put("label", anon.text(e.label()));
            if (e.value() instanceof Number num) {
                item.set("value", mapper.valueToTree(num));
            } else {
                item.put("value", anon.text(String.valueOf(e.value())));
            }
        }
        o.put("suggestedInvestigation", anon.text(f.suggestedInvestigation()));
        o.put("limitations", anon.text(f.limitations()));
        return o;
    }

    /**
     * The recommendation with every name anonymized. The SQL is rebuilt from placeholders rather than
     * pattern-replaced, because the index name itself embeds the table and column names.
     */
    ObjectNode recommendation(IndexRecommendation r, int index, Anonymizer anon) {
        ObjectNode o = mapper.createObjectNode();
        o.put("index", index);
        String table = anon.relation(r.relation());
        List<String> columns = r.columns().stream().map(anon::column).toList();
        o.put("table", table);
        ArrayNode cols = o.putArray("columns");
        columns.forEach(cols::add);
        o.put("sql", anon.enabled()
                ? "CREATE INDEX CONCURRENTLY index_suggested ON " + table + " (" + String.join(", ", columns) + ");"
                : r.sql());
        o.put("confidence", r.confidence().name());
        o.put("rationale", anon.text(r.rationale(), r.columns()));
        o.put("tradeOffs", anon.text(r.tradeOffs(), r.columns()));
        ArrayNode caveats = o.putArray("caveats");
        r.caveats().forEach(c -> caveats.add(anon.text(c, r.columns())));
        ArrayNode nodes = o.putArray("nodeIds");
        r.nodeIds().forEach(nodes::add);
        ArrayNode basedOn = o.putArray("basedOnRules");
        r.basedOn().forEach(basedOn::add);
        return o;
    }

    private static void putText(ObjectNode o, String key, String value) {
        if (value != null) {
            o.put(key, value);
        }
    }

    /** Rounded, and written as a plain integer when whole (never "4E+3"), so models read it reliably. */
    static void putNumber(ObjectNode o, String key, Double value, int scale) {
        if (value == null) {
            return;
        }
        double rounded = BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
        if (rounded == Math.rint(rounded) && Math.abs(rounded) < 1e15) {
            o.put(key, (long) rounded);
        } else {
            o.put(key, rounded);
        }
    }

    private static void putLong(ObjectNode o, String key, Long value) {
        if (value != null) {
            o.put(key, value);
        }
    }

    /** Every number in the context, including numbers written inside text (titles, conditions). */
    static Set<Double> collectNumbers(JsonNode root) {
        Set<Double> numbers = new java.util.HashSet<>();
        collect(root, numbers);
        return numbers;
    }

    private static void collect(JsonNode node, Set<Double> out) {
        if (node.isNumber()) {
            out.add(node.asDouble());
        } else if (node.isTextual()) {
            NumberVerifier.extract(node.asText()).forEach(m -> out.addAll(m.values()));
        } else if (node.isContainerNode()) {
            node.elements().forEachRemaining(child -> collect(child, out));
            if (node.isObject()) {
                node.fieldNames().forEachRemaining(name -> NumberVerifier.extract(name).forEach(m -> out.addAll(m.values())));
            }
        }
    }
}
