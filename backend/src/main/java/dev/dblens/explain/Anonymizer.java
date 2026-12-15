package dev.dblens.explain;

import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces schema, table, alias, index and column names and string literals with placeholders
 * ({@code table_1}, {@code col_2}, {@code value_1}) before plan details are sent to a cloud model, and
 * restores them in the answer.
 *
 * <p>Names come from the plan's structured fields; columns come from parsing PostgreSQL's printed
 * conditions (Filter, Index Cond, Sort Key…). Free text written by DBLens itself (finding titles and
 * explanations) is only scanned for names already known and for exact condition strings, so ordinary
 * English words are never mistaken for columns. Literal values in conditions are always replaced,
 * because they can be real data (emails, ids).
 */
public final class Anonymizer {

    private enum Kind {
        SCHEMA("schema"), TABLE("table"), ALIAS("alias"), INDEX("index"), CTE("cte"), COLUMN("col"), VALUE("value");

        final String prefix;

        Kind(String prefix) {
            this.prefix = prefix;
        }
    }

    /** Keys whose values are printed SQL expressions. */
    public static final Set<String> CONDITION_KEYS = Set.of(
            "Filter", "Index Cond", "Recheck Cond", "Hash Cond", "Merge Cond", "Join Filter", "One-Time Filter",
            "TID Cond", "Sort Key", "Group Key", "Presorted Key", "Cache Key", "Order By", "Hash Key");

    private static final Set<String> KEYWORDS = Set.of(
            "and", "or", "not", "null", "is", "true", "false", "any", "all", "some", "in", "like", "ilike", "similar",
            "between", "case", "when", "then", "else", "end", "asc", "desc", "nulls", "first", "last", "distinct",
            "as", "on", "using", "with", "without", "time", "zone", "array", "row", "subplan", "initplan", "returns",
            "exists", "interval", "collate", "unknown", "default", "current_date", "current_timestamp", "now");

    /** A type name after "::", copied unchanged (types are not identifiers to anonymize). */
    private static final Pattern CAST_TYPE = Pattern.compile(
            "::(?:(?:timestamp|time)(?: with(?:out)? time zone)?|character varying|double precision|bit varying"
                    + "|\"[^\"]+\"|[A-Za-z_][A-Za-z0-9_]*)(?:\\[\\])?", Pattern.CASE_INSENSITIVE);

    /** Placeholders in a model's answer; case-insensitive because models capitalise them ("Table_1 is…"). */
    private static final Pattern TOKEN = Pattern.compile("(?<![A-Za-z0-9_$])(schema|table|alias|index|cte|col|value)_(\\d+)(?![A-Za-z0-9_$])",
            Pattern.CASE_INSENSITIVE);

    private final boolean enabled;
    private final Map<String, String> tokens = new HashMap<>();          // "table:orders" -> "table_1"
    private final Map<String, String> originals = new HashMap<>();       // "table_1" -> "orders"
    private final Map<Kind, Integer> counters = new HashMap<>();
    private final Map<String, String> conditions = new LinkedHashMap<>(); // original condition -> anonymized

    private Anonymizer(boolean enabled) {
        this.enabled = enabled;
    }

    /** An anonymizer that leaves everything unchanged (local models, or the user opted out). */
    public static Anonymizer disabled() {
        return new Anonymizer(false);
    }

    /** Learns every name in the plan. Deterministic: the same plan always gives the same placeholders. */
    public static Anonymizer forPlan(PlanNode root) {
        Anonymizer a = new Anonymizer(true);
        root.walk(a::learnStructured);
        root.walk(a::learnConditions);
        return a;
    }

    /**
     * Learns the names of several plans at once (for a comparison), so the same table gets the same
     * placeholder in both. Deterministic for the same plans in the same order.
     */
    public static Anonymizer forPlans(PlanNode... roots) {
        Anonymizer a = new Anonymizer(true);
        for (PlanNode root : roots) {
            root.walk(a::learnStructured);
        }
        for (PlanNode root : roots) {
            root.walk(a::learnConditions);
        }
        return a;
    }

    public boolean enabled() {
        return enabled;
    }

    /** Placeholder for a structured field value (relation, alias, index, schema). */
    public String relation(String name) {
        return enabled && name != null ? tokens.getOrDefault(key(Kind.TABLE, name), name) : name;
    }

    public String alias(String name) {
        if (!enabled || name == null) {
            return name;
        }
        String asTable = tokens.get(key(Kind.TABLE, name));
        return asTable != null ? asTable : tokens.getOrDefault(key(Kind.ALIAS, name), name);
    }

    public String index(String name) {
        return enabled && name != null ? tokens.getOrDefault(key(Kind.INDEX, name), name) : name;
    }

    public String schema(String name) {
        return enabled && name != null ? tokens.getOrDefault(key(Kind.SCHEMA, name), name) : name;
    }

    /** Placeholder for a column name seen in the plan's conditions, or the name itself if unknown. */
    public String column(String name) {
        return enabled && name != null ? tokens.getOrDefault(key(Kind.COLUMN, name), name) : name;
    }

    /**
     * Free text that is known to mention specific columns (e.g. an index recommendation's rationale):
     * like {@link #text}, plus those columns, and only those, replaced as whole words.
     */
    public String text(String text, java.util.Collection<String> columns) {
        String out = text(text);
        if (!enabled || out == null) {
            return out;
        }
        for (String c : columns) {
            String token = tokens.get(key(Kind.COLUMN, c));
            if (token != null) {
                out = out.replaceAll("(?<![A-Za-z0-9_$])" + Pattern.quote(c) + "(?![A-Za-z0-9_$])", Matcher.quoteReplacement(token));
            }
        }
        return out;
    }

    /** A printed condition or sort/group key with every identifier and literal replaced. */
    public String condition(String text) {
        if (!enabled || text == null) {
            return text;
        }
        String known = conditions.get(text);
        return known != null ? known : rewriteCondition(text, false);
    }

    /**
     * Free text (finding titles, explanations, evidence, the user's question): replaces exact condition
     * strings, known structural names and quoted literals, but never treats other words as columns.
     */
    public String text(String text) {
        if (!enabled || text == null) {
            return text;
        }
        String out = text;
        List<String> conds = new ArrayList<>(conditions.keySet());
        conds.sort(Comparator.comparingInt(String::length).reversed());
        for (String c : conds) {
            out = out.replace(c, conditions.get(c));
        }
        List<Map.Entry<String, String>> names = new ArrayList<>();
        for (Map.Entry<String, String> e : tokens.entrySet()) {
            String kind = e.getKey().substring(0, e.getKey().indexOf(':'));
            if (!kind.equals(Kind.COLUMN.name()) && !kind.equals(Kind.VALUE.name())) {
                names.add(Map.entry(e.getKey().substring(e.getKey().indexOf(':') + 1), e.getValue()));
            }
        }
        names.sort(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getKey().length()).reversed());
        for (Map.Entry<String, String> e : names) {
            out = out.replaceAll("(?<![A-Za-z0-9_$])" + Pattern.quote(e.getKey()) + "(?![A-Za-z0-9_$])",
                    Matcher.quoteReplacement(e.getValue()));
        }
        return replaceKnownLiterals(out);
    }

    /** Original names of one kind learned from the plan (e.g. every column seen in its conditions). */
    private Set<String> names(Kind kind) {
        Set<String> out = new java.util.TreeSet<>();
        String prefix = kind.name() + ":";
        tokens.keySet().stream().filter(k -> k.startsWith(prefix)).forEach(k -> out.add(k.substring(prefix.length())));
        return out;
    }

    /** Every column name seen in the plan's printed conditions and keys. */
    public Set<String> columnNames() {
        return names(Kind.COLUMN);
    }

    /** Every index name in the plan. */
    public Set<String> indexNames() {
        return names(Kind.INDEX);
    }

    /** Every schema name in the plan. */
    public Set<String> schemaNames() {
        return names(Kind.SCHEMA);
    }

    /** Every alias and CTE name in the plan. */
    public Set<String> aliasNames() {
        Set<String> out = new java.util.TreeSet<>(names(Kind.ALIAS));
        out.addAll(names(Kind.CTE));
        return out;
    }

    /** Every string literal seen in the plan's conditions. */
    public Set<String> literalValues() {
        return names(Kind.VALUE);
    }

    /** Every table name in the plan. */
    public Set<String> tableNames() {
        return names(Kind.TABLE);
    }

    /** The real name behind a placeholder (any case), or null if it isn't one of this plan's placeholders. */
    public String original(String token) {
        return token == null ? null : originals.get(token.strip().toLowerCase(Locale.ROOT));
    }

    /** Puts the real names back into a model's answer. Unknown placeholders are left as they are. */
    public String restore(String text) {
        if (!enabled || text == null) {
            return text;
        }
        Matcher m = TOKEN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String token = m.group(1).toLowerCase(Locale.ROOT) + "_" + m.group(2);
            m.appendReplacement(sb, Matcher.quoteReplacement(originals.getOrDefault(token, m.group())));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ---- learning ----

    private void learnStructured(PlanNode node) {
        if (node.schema() != null) {
            token(Kind.SCHEMA, node.schema());
        }
        if (node.relationName() != null) {
            token(Kind.TABLE, node.relationName());
        }
        if (node.alias() != null && !node.alias().equals(node.relationName())
                && !tokens.containsKey(key(Kind.TABLE, node.alias()))) {
            token(Kind.ALIAS, node.alias());
        }
        if (node.indexName() != null) {
            token(Kind.INDEX, node.indexName());
        }
        Object cte = node.details().get("CTE Name");
        if (cte instanceof String s) {
            token(Kind.CTE, s);
        }
    }

    private void learnConditions(PlanNode node) {
        for (Map.Entry<String, Object> e : node.details().entrySet()) {
            if (!CONDITION_KEYS.contains(e.getKey())) {
                continue;
            }
            if (e.getValue() instanceof String s) {
                conditions.computeIfAbsent(s, c -> rewriteCondition(c, true));
            } else if (e.getValue() instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof String s) {
                        conditions.computeIfAbsent(s, c -> rewriteCondition(c, true));
                    }
                }
            }
        }
    }

    /** Tokenizes a printed expression, replacing literals and identifiers. Learns new columns if asked. */
    private String rewriteCondition(String text, boolean learn) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        int n = text.length();
        Matcher cast = CAST_TYPE.matcher(text);
        while (i < n) {
            char c = text.charAt(i);
            if (c == ':' && cast.find(i) && cast.start() == i) {
                out.append(cast.group());
                i = cast.end();
            } else if (c == '\'') {
                int end = i + 1;
                StringBuilder value = new StringBuilder();
                while (end < n) {
                    if (text.charAt(end) == '\'' && end + 1 < n && text.charAt(end + 1) == '\'') {
                        value.append('\'');
                        end += 2;
                    } else if (text.charAt(end) == '\'') {
                        break;
                    } else {
                        value.append(text.charAt(end++));
                    }
                }
                String literal = value.toString();
                String token = learn ? token(Kind.VALUE, literal) : tokens.getOrDefault(key(Kind.VALUE, literal), "value_?");
                out.append('\'').append(token).append('\'');
                i = Math.min(end + 1, n);
            } else if (c == '"' || Character.isLetter(c) || c == '_') {
                int end = i + 1;
                if (c == '"') {
                    while (end < n && text.charAt(end) != '"') {
                        end++;
                    }
                    end = Math.min(end + 1, n);
                } else {
                    while (end < n && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '_' || text.charAt(end) == '$')) {
                        end++;
                    }
                }
                String word = text.substring(i, end);
                out.append(identifier(word, text, end, learn));
                i = end;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    private String identifier(String word, String text, int end, boolean learn) {
        String bare = word;
        boolean functionCall = end < text.length() && text.charAt(end) == '(';
        boolean keyword = !word.startsWith("\"") && KEYWORDS.contains(word.toLowerCase(Locale.ROOT));
        // Known structural names are always replaced, even where they look like keywords or calls.
        for (Kind k : List.of(Kind.TABLE, Kind.ALIAS, Kind.SCHEMA, Kind.INDEX, Kind.CTE)) {
            String t = tokens.get(key(k, bare));
            if (t != null) {
                return t;
            }
        }
        if (functionCall || keyword) {
            return word;
        }
        String known = tokens.get(key(Kind.COLUMN, bare));
        if (known != null) {
            return known;
        }
        return learn ? token(Kind.COLUMN, bare) : word;
    }

    private String replaceKnownLiterals(String text) {
        Matcher m = Pattern.compile("'((?:[^']|'')*)'").matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String literal = m.group(1).replace("''", "'");
            String token = tokens.get(key(Kind.VALUE, literal));
            m.appendReplacement(sb, Matcher.quoteReplacement(token != null ? "'" + token + "'" : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String token(Kind kind, String name) {
        return tokens.computeIfAbsent(key(kind, name), k -> {
            int next = counters.merge(kind, 1, Integer::sum);
            String token = kind.prefix + "_" + next;
            originals.put(token, name);
            return token;
        });
    }

    private static String key(Kind kind, String name) {
        return kind.name() + ":" + name;
    }
}
