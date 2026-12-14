package dev.dblens.explain;

import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which columns the plan shows for each table, read from the printed conditions and keys (Filter,
 * Index Cond, Hash Cond, Sort Key…). Used to check columns an AI proposes for an index: a column the
 * plan never mentions may be real, but DBLens can't confirm it, so the suggestion is flagged.
 *
 * <p>Works on placeholders internally (an enabled {@link Anonymizer} parses the conditions reliably), and
 * accepts either placeholders or real names, depending on whether the request was anonymized.
 */
public final class ColumnCatalog {

    /** How well the plan supports a proposed column. */
    public enum Status {
        /** The plan shows this column in a condition or key on the proposed table. */
        ON_TABLE,
        /** The plan shows this column, but not on the proposed table. */
        OTHER_TABLE,
        /** The plan never mentions this column. */
        NOT_IN_PLAN
    }

    /** One checked column. {@code name} is the real name when the plan knows it. */
    public record Column(String name, Status status) {}

    /**
     * @param table       real table name, or the name as written if unknown
     * @param tableKnown  the plan scans this table
     * @param columns     each proposed column with its status
     */
    public record Check(String table, boolean tableKnown, List<Column> columns) {

        public Check {
            columns = List.copyOf(columns);
        }

        public boolean allOnTable() {
            return tableKnown && columns.stream().allMatch(c -> c.status() == Status.ON_TABLE);
        }
    }

    private static final Pattern COLUMN = Pattern.compile("(?:\\b([a-z]+_\\d+)\\.)?\\b(col_\\d+)\\b");

    private final Anonymizer anon;
    private final Map<String, Set<String>> columnsByTable = new HashMap<>(); // table token -> column tokens
    private final Set<String> allColumns = new HashSet<>();

    private ColumnCatalog(Anonymizer anon) {
        this.anon = anon;
    }

    public static ColumnCatalog forPlan(PlanNode root) {
        ColumnCatalog c = new ColumnCatalog(Anonymizer.forPlan(root));
        Map<String, String> qualifierToTable = new HashMap<>();
        root.walk(n -> {
            if (n.relationName() != null) {
                String table = c.anon.relation(n.relationName());
                qualifierToTable.put(table, table);
                if (n.alias() != null) {
                    qualifierToTable.put(c.anon.alias(n.alias()), table);
                }
            }
        });
        root.walk(n -> c.learn(n, qualifierToTable));
        return c;
    }

    private void learn(PlanNode node, Map<String, String> qualifierToTable) {
        String ownTable = node.relationName() != null ? anon.relation(node.relationName()) : null;
        for (Map.Entry<String, Object> e : node.details().entrySet()) {
            if (!Anonymizer.CONDITION_KEYS.contains(e.getKey())) {
                continue;
            }
            List<String> texts = new ArrayList<>();
            if (e.getValue() instanceof String s) {
                texts.add(s);
            } else if (e.getValue() instanceof List<?> list) {
                list.stream().filter(String.class::isInstance).map(String.class::cast).forEach(texts::add);
            }
            for (String text : texts) {
                Matcher m = COLUMN.matcher(anon.condition(text));
                while (m.find()) {
                    String column = m.group(2);
                    allColumns.add(column);
                    String table = m.group(1) != null ? qualifierToTable.get(m.group(1)) : ownTable;
                    if (table != null) {
                        columnsByTable.computeIfAbsent(table, k -> new HashSet<>()).add(column);
                    }
                }
            }
        }
    }

    /**
     * Checks a proposed index.
     *
     * @param anonymized whether the names are placeholders (table_1, col_2) or real names
     */
    public Check check(String table, List<String> columns, boolean anonymized) {
        String tableToken = anonymized ? lower(table) : token(table, anon.tableNames(), anon::relation);
        boolean tableKnown = tableToken != null && anon.original(tableToken) != null && tableToken.startsWith("table_");
        Set<String> onTable = tableKnown ? columnsByTable.getOrDefault(tableToken, Set.of()) : Set.of();
        List<Column> out = new ArrayList<>();
        for (String column : columns) {
            String token = anonymized ? lower(column) : token(column, anon.columnNames(), anon::column);
            boolean known = token != null && allColumns.contains(token);
            Status status = known && onTable.contains(token) ? Status.ON_TABLE : known ? Status.OTHER_TABLE : Status.NOT_IN_PLAN;
            out.add(new Column(known ? anon.original(token) : column, status));
        }
        String tableName = tableKnown ? anon.original(tableToken) : table;
        return new Check(tableName, tableKnown, out);
    }

    /** Real name (any case, optionally quoted) to placeholder, or null if the plan doesn't know it. */
    private static String token(String name, Set<String> known, java.util.function.UnaryOperator<String> toToken) {
        if (name == null) {
            return null;
        }
        String bare = name.strip().replaceAll("^\"|\"$", "");
        for (String k : known) {
            if (k.equalsIgnoreCase(bare)) {
                return toToken.apply(k);
            }
        }
        return null;
    }

    private static String lower(String s) {
        return s == null ? null : s.strip().toLowerCase(Locale.ROOT);
    }
}
