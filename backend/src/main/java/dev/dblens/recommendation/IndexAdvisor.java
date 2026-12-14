package dev.dblens.recommendation;

import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.rules.FilterDiscardsRowsRule;
import dev.dblens.analysis.rules.RepeatedExecutionRule;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.recommendation.PredicateParser.Kind;
import dev.dblens.recommendation.PredicateParser.Predicate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds conservative index recommendations from analyzer findings.
 *
 * <p>An index is suggested only when a finding shows work an index could avoid (a filter discarding
 * most rows, an un-indexed nested-loop inner side) <em>and</em> the condition consists of simple
 * column comparisons. It never claims an index is "missing" from a sequential scan alone, and it
 * never runs the SQL.
 */
public final class IndexAdvisor {

    private static final int MAX_COLUMNS = 3;

    static final String TRADE_OFFS = "Every index slows down INSERT, UPDATE and DELETE on the table and takes disk "
            + "space and cache memory. CREATE INDEX CONCURRENTLY avoids blocking writes while it builds, but takes longer "
            + "and can't run inside a transaction block. After creating it, run EXPLAIN (ANALYZE, BUFFERS) again to "
            + "confirm PostgreSQL uses it, and drop it if it doesn't.";

    private static final String CHECK_EXISTING = "DBLens can't see the table's existing indexes: check them first "
            + "(\\d %s in psql); an existing index with these leading columns may already cover this.";

    public List<IndexRecommendation> recommend(ParsedPlan plan, List<Finding> findings) {
        Map<String, PlanNode> nodes = new HashMap<>();
        plan.root().walk(n -> nodes.put(n.id(), n));

        Map<String, Draft> drafts = new LinkedHashMap<>();
        for (Finding finding : findings) {
            switch (finding.ruleId()) {
                case FilterDiscardsRowsRule.SEQ_SCAN_ID -> forScan(nodes.get(finding.nodeIds().get(0)), finding, false)
                        .ifPresent(d -> merge(drafts, d));
                case FilterDiscardsRowsRule.INDEX_SCAN_ID -> forScan(nodes.get(finding.nodeIds().get(0)), finding, true)
                        .ifPresent(d -> merge(drafts, d));
                case RepeatedExecutionRule.NESTED_LOOP_ID -> forNestedLoopInner(nodes.get(finding.nodeIds().get(1)), finding)
                        .ifPresent(d -> merge(drafts, d));
                default -> { }
            }
        }

        List<IndexRecommendation> result = new ArrayList<>();
        int i = 1;
        for (Draft d : drafts.values()) {
            result.add(d.build("rec-" + i++));
        }
        return result;
    }

    /** Filter on a scan: index the filtered columns, plus the existing index condition for index scans. */
    private Optional<Draft> forScan(PlanNode node, Finding finding, boolean hasIndex) {
        if (node == null || node.relationName() == null) {
            return Optional.empty();
        }
        List<Predicate> predicates = new ArrayList<>();
        if (hasIndex) {
            String cond = string(node, "Index Cond") != null ? string(node, "Index Cond") : string(node, "Recheck Cond");
            Optional<List<Predicate>> indexCond = PredicateParser.parse(cond);
            if (indexCond.isEmpty()) {
                return Optional.empty();
            }
            predicates.addAll(indexCond.get());
        }
        Optional<List<Predicate>> filter = PredicateParser.parse(string(node, "Filter"));
        if (filter.isEmpty()) {
            return Optional.empty();
        }
        predicates.addAll(filter.get());

        List<String> columns = order(ownColumns(node, predicates));
        if (columns.isEmpty()) {
            return Optional.empty();
        }
        boolean hasEquality = ownColumns(node, predicates).stream().anyMatch(p -> p.kind() != Kind.RANGE);
        String rationale = hasIndex
                ? String.format("%s uses only part of the condition; the filter %s is applied row by row afterwards. "
                        + "An index on (%s), equality columns first, lets PostgreSQL find the matching rows directly.",
                        node.indexName(), string(node, "Filter"), String.join(", ", columns))
                : String.format("The sequential scan applies %s to every row of %s and keeps very few. An index on (%s) "
                        + "lets PostgreSQL read only the matching rows.", string(node, "Filter"), node.relationName(),
                        String.join(", ", columns));

        List<String> caveats = new ArrayList<>();
        caveats.add(String.format(CHECK_EXISTING, qualified(node)));
        if (!hasIndex && filter.get().size() == 1 && filter.get().get(0).kind() == Kind.EQUALITY) {
            caveats.add("If queries almost always filter on the same value (" + filter.get().get(0).text() + "), a partial "
                    + "index (… WHERE " + filter.get().get(0).text() + ") can be much smaller.");
        }
        caveats.add("Worth it only if this query is frequent or slow enough to matter.");
        return Optional.of(new Draft(node, columns, rationale, caveats,
                hasEquality ? Confidence.MEDIUM : Confidence.LOW, finding.ruleId()));
    }

    /** Un-indexed inner side of a nested loop: index the join key so each loop becomes a lookup. */
    private Optional<Draft> forNestedLoopInner(PlanNode inner, Finding finding) {
        if (inner == null || !"Seq Scan".equals(inner.nodeType()) || inner.relationName() == null) {
            return Optional.empty();
        }
        Optional<List<Predicate>> filter = PredicateParser.parse(string(inner, "Filter"));
        if (filter.isEmpty()) {
            return Optional.empty();
        }
        List<Predicate> own = ownColumns(inner, filter.get());
        if (own.stream().noneMatch(p -> p.kind() == Kind.JOIN)) {
            return Optional.empty();
        }
        List<String> columns = order(own);
        String rationale = String.format("Each of the nested loop's executions scans all of %s to find rows matching %s. "
                + "An index on (%s) turns each execution into an index lookup.", inner.relationName(),
                string(inner, "Filter"), String.join(", ", columns));
        return Optional.of(new Draft(inner, columns, rationale,
                List.of(String.format(CHECK_EXISTING, qualified(inner)),
                        "With an index, PostgreSQL may also switch to a different join method; compare the new plan."),
                Confidence.MEDIUM, finding.ruleId()));
    }

    /**
     * The predicates on the scanned table's own columns. A join written as {@code c.id = customer_id}
     * is turned around so its column is the scanned table's; a join between two other tables is dropped.
     */
    private static List<Predicate> ownColumns(PlanNode node, List<Predicate> predicates) {
        List<Predicate> own = new ArrayList<>();
        for (Predicate p : predicates) {
            if (belongsTo(node, p) && !(p.kind() == Kind.JOIN && p.qualifier() == null && isOwn(node, p.otherQualifier())
                    && p.otherQualifier() != null)) {
                own.add(p);
            } else if (p.kind() == Kind.JOIN && belongsTo(node, p.swapped())) {
                own.add(p.swapped());
            }
        }
        return own;
    }

    private static boolean isOwn(PlanNode node, String qualifier) {
        return qualifier != null && (qualifier.equals(node.alias()) || qualifier.equals(node.relationName()));
    }

    private static List<String> order(List<Predicate> predicates) {
        Set<String> equality = new LinkedHashSet<>();
        Set<String> range = new LinkedHashSet<>();
        for (Predicate p : predicates) {
            (p.kind() == Kind.RANGE ? range : equality).add(p.column());
        }
        range.removeAll(equality);
        List<String> columns = new ArrayList<>(equality);
        if (!range.isEmpty()) {
            columns.add(range.iterator().next());
        }
        return columns.size() > MAX_COLUMNS ? columns.subList(0, MAX_COLUMNS) : columns;
    }

    /** True if the predicate's column is on the scanned table (unqualified, or qualified by its alias or name). */
    private static boolean belongsTo(PlanNode node, Predicate p) {
        return p.qualifier() == null || p.qualifier().equals(node.alias()) || p.qualifier().equals(node.relationName());
    }

    private static void merge(Map<String, Draft> drafts, Draft d) {
        String key = d.node.relationName() + "(" + String.join(",", d.columns) + ")";
        Draft existing = drafts.get(key);
        if (existing == null) {
            drafts.put(key, d);
        } else {
            existing.nodeIds.add(d.node.id());
            existing.basedOn.add(d.basedOn.iterator().next());
        }
    }

    private static String qualified(PlanNode node) {
        return node.schema() != null ? node.schema() + "." + node.relationName() : node.relationName();
    }

    private static String string(PlanNode node, String key) {
        Object v = node.details().get(key);
        return v instanceof String s ? s : null;
    }

    private static final class Draft {
        final PlanNode node;
        final List<String> columns;
        final String rationale;
        final List<String> caveats;
        final Confidence confidence;
        final Set<String> basedOn = new LinkedHashSet<>();
        final Set<String> nodeIds = new LinkedHashSet<>();

        Draft(PlanNode node, List<String> columns, String rationale, List<String> caveats, Confidence confidence,
              String ruleId) {
            this.node = node;
            this.columns = columns;
            this.rationale = rationale;
            this.caveats = caveats;
            this.confidence = confidence;
            basedOn.add(ruleId);
            nodeIds.add(node.id());
        }

        IndexRecommendation build(String id) {
            String table = node.relationName().replace("\"", "");
            String name = ("idx_" + table + "_" + String.join("_", columns.stream()
                    .map(c -> c.replace("\"", "")).toList())).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
            if (name.length() > 63) {
                name = name.substring(0, 63);
            }
            String sql = String.format("CREATE INDEX CONCURRENTLY %s ON %s (%s);", name, qualified(node),
                    String.join(", ", columns));
            return new IndexRecommendation(id, node.relationName(), columns, sql, rationale, TRADE_OFFS, caveats,
                    confidence, List.copyOf(basedOn), List.copyOf(nodeIds));
        }
    }
}
