package dev.dblens.plan.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns plans copied from psql's default (aligned) output back into plain JSON.
 *
 * <p>psql prints JSON plans with a "QUERY PLAN" header, a dashed rule, a leading space and a
 * trailing {@code +} continuation marker on every line, and a "(1 row)" footer. This removes exactly
 * those decorations and nothing else, so it never alters the JSON itself.
 */
final class PsqlOutputCleaner {

    private static final Pattern RULE = Pattern.compile("^-{3,}\\s*$");
    private static final Pattern FOOTER = Pattern.compile("^\\(\\d+ rows?\\)\\s*$");
    private static final Pattern CONTINUATION = Pattern.compile("\\s*\\+\\s*$");

    private PsqlOutputCleaner() {}

    /** True if the text looks like psql aligned output rather than raw JSON. */
    static boolean looksLikePsqlOutput(String text) {
        String[] lines = text.strip().split("\\R", 3);
        return lines.length >= 2
                && lines[0].strip().equalsIgnoreCase("QUERY PLAN")
                && RULE.matcher(lines[1]).matches();
    }

    static String clean(String text) {
        String[] lines = text.strip().split("\\R");
        List<String> out = new ArrayList<>(lines.length);
        for (int i = 2; i < lines.length; i++) {
            String line = lines[i];
            if (FOOTER.matcher(line.strip()).matches()) {
                break;
            }
            if (line.startsWith(" ")) {
                line = line.substring(1);
            }
            out.add(CONTINUATION.matcher(line).replaceFirst(""));
        }
        return String.join("\n", out);
    }
}
