package dev.dblens.recommendation;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts simple, indexable predicates from PostgreSQL's printed conditions, such as
 * {@code ((status = 'pending'::text) AND (total > '100'::numeric))}.
 *
 * <p>Deliberately conservative: anything it does not fully understand (OR, functions or arithmetic on
 * a column, LIKE, casts that change the column's type, subqueries) makes the whole condition
 * unsupported, so no recommendation is built from a guess.
 */
final class PredicateParser {

    enum Kind {
        /** column = constant, column IS NULL, column = ANY(constant array). */
        EQUALITY,
        /** column compared with a value from another table (join key). Indexed like equality. */
        JOIN,
        /** column &lt;, &lt;=, &gt;, &gt;= constant. */
        RANGE
    }

    /**
     * @param qualifier      alias or table name before the column, or null
     * @param otherQualifier for JOIN: qualifier of the column on the other side
     * @param otherColumn    for JOIN: the column on the other side
     * @param text           the term as printed by PostgreSQL
     */
    record Predicate(String qualifier, String column, Kind kind, String text, String otherQualifier, String otherColumn) {

        Predicate(String qualifier, String column, Kind kind, String text) {
            this(qualifier, column, kind, text, null, null);
        }

        /** For a JOIN predicate, the same condition seen from the other side. */
        Predicate swapped() {
            return new Predicate(otherQualifier, otherColumn, kind, text, qualifier, column);
        }
    }

    private static final String IDENT = "(?:[a-z_][a-z0-9_$]*|\"(?:[^\"]|\"\")+\")";
    // Optional "alias." qualifier, then the column, optionally wrapped as "(column)::type" (PostgreSQL
    // prints this for varchar columns compared with text).
    private static final Pattern COLUMN_SIDE = Pattern.compile(
            "^(?:\\((?:(" + IDENT + ")\\.)?(" + IDENT + ")\\)::[a-z ]+(?:\\[\\])?|(?:(" + IDENT + ")\\.)?(" + IDENT + "))$");
    private static final Pattern IS_NULL = Pattern.compile("^(.+?)\\s+IS\\s+NULL$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMPARISON = Pattern.compile("^(.+?)\\s+(=|<=|>=|<|>)\\s+(.+)$");
    private static final Pattern CONSTANT = Pattern.compile(
            "^(?:'(?:[^']|'')*'(?:::[a-z ]+(?:\\[\\])?)?|-?\\d+(?:\\.\\d+)?(?:::[a-z ]+)?|\\$\\d+|ANY\\s+\\('(?:[^']|'')*'::[a-z ]+\\[\\]\\)|true|false)$",
            Pattern.CASE_INSENSITIVE);

    private PredicateParser() {}

    /** The AND-ed simple predicates of a condition, or empty if any part is unsupported. */
    static Optional<List<Predicate>> parse(String condition) {
        if (condition == null || condition.isBlank()) {
            return Optional.empty();
        }
        List<String> terms = splitTopLevel(stripOuterParens(condition.strip()), "AND");
        if (terms == null) {
            return Optional.empty();
        }
        List<Predicate> predicates = new ArrayList<>();
        for (String term : terms) {
            String t = stripOuterParens(term.strip());
            if (splitTopLevel(t, "OR") == null || splitTopLevel(t, "OR").size() > 1) {
                return Optional.empty();
            }
            Optional<Predicate> p = term(t);
            if (p.isEmpty()) {
                return Optional.empty();
            }
            predicates.add(p.get());
        }
        return Optional.of(predicates);
    }

    private static Optional<Predicate> term(String t) {
        Matcher isNull = IS_NULL.matcher(t);
        if (isNull.matches()) {
            return column(isNull.group(1)).map(c -> new Predicate(c[0], c[1], Kind.EQUALITY, t));
        }
        Matcher cmp = COMPARISON.matcher(t);
        if (!cmp.matches()) {
            return Optional.empty();
        }
        String left = cmp.group(1).strip();
        String op = cmp.group(2);
        String right = cmp.group(3).strip();

        Optional<String[]> leftCol = column(left);
        Optional<String[]> rightCol = column(right);
        Kind kind = op.equals("=") ? Kind.EQUALITY : Kind.RANGE;
        if (leftCol.isPresent() && CONSTANT.matcher(right).matches()) {
            return Optional.of(new Predicate(leftCol.get()[0], leftCol.get()[1], kind, t));
        }
        if (rightCol.isPresent() && CONSTANT.matcher(left).matches()) {
            return Optional.of(new Predicate(rightCol.get()[0], rightCol.get()[1], kind, t));
        }
        if (leftCol.isPresent() && rightCol.isPresent() && kind == Kind.EQUALITY) {
            // Join key; the caller decides which side belongs to the scanned table.
            return Optional.of(new Predicate(leftCol.get()[0], leftCol.get()[1], Kind.JOIN, t,
                    rightCol.get()[0], rightCol.get()[1]));
        }
        return Optional.empty();
    }

    /** [qualifier or null, column] if the text is a plain (possibly cast) column reference. */
    private static Optional<String[]> column(String text) {
        Matcher m = COLUMN_SIDE.matcher(text.strip());
        if (!m.matches()) {
            return Optional.empty();
        }
        return m.group(2) != null
                ? Optional.of(new String[] {m.group(1), m.group(2)})
                : Optional.of(new String[] {m.group(3), m.group(4)});
    }

    /** Removes parentheses that wrap the entire expression, repeatedly. */
    static String stripOuterParens(String s) {
        while (s.startsWith("(") && s.endsWith(")") && matchingParen(s, 0) == s.length() - 1) {
            s = s.substring(1, s.length() - 1).strip();
        }
        return s;
    }

    /**
     * Splits on a keyword (AND/OR) at nesting depth zero, outside quotes. Returns null if the
     * parentheses or quotes are unbalanced.
     */
    static List<String> splitTopLevel(String s, String keyword) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        boolean inString = false;
        int start = 0;
        String token = " " + keyword + " ";
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'') {
                inString = !inString;
            } else if (!inString && c == '(') {
                depth++;
            } else if (!inString && c == ')') {
                depth--;
                if (depth < 0) {
                    return null;
                }
            } else if (!inString && depth == 0 && s.regionMatches(true, i, token, 0, token.length())) {
                parts.add(s.substring(start, i));
                start = i + token.length();
                i = start - 1;
            }
        }
        if (depth != 0 || inString) {
            return null;
        }
        parts.add(s.substring(start));
        return parts;
    }

    private static int matchingParen(String s, int open) {
        int depth = 0;
        boolean inString = false;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\'') {
                inString = !inString;
            } else if (!inString && c == '(') {
                depth++;
            } else if (!inString && c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }
}
