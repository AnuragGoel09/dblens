package dev.dblens.explain;

import dev.dblens.explain.llm.ChatMessage;
import dev.dblens.explain.llm.ToolSpec;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds real names or values from a plan in what DBLens sent to a model, to prove anonymization works.
 * Checks tables, schemas, indexes, aliases, columns and string literals. Very short or generic names
 * (fewer than {@value #MIN_LENGTH} characters, or words DBLens's own fixed prompt text uses) are skipped,
 * because they can't be told apart from ordinary words.
 */
public final class LeakCheck {

    static final int MIN_LENGTH = 4;

    private LeakCheck() {}

    /** Names and values from the plan that appear as whole words in the messages. */
    public static List<String> leaks(PlanNode root, List<ChatMessage> messages) {
        Anonymizer learned = Anonymizer.forPlan(root);
        Set<String> names = new LinkedHashSet<>();
        names.addAll(learned.tableNames());
        names.addAll(learned.indexNames());
        names.addAll(learned.aliasNames());
        names.addAll(learned.columnNames());
        names.addAll(learned.literalValues());
        learned.schemaNames().stream().filter(s -> !s.equals("public")).forEach(names::add);

        String fixed = (PlanAgent.SYSTEM_PROMPT + ExplanationService.SYSTEM_PROMPT + ReviewService.SYSTEM_PROMPT
                + ComparisonExplainer.SYSTEM_PROMPT + PlanAgent.FINAL_NUDGE + toolText()
                + String.join("\n", dev.dblens.comparison.PlanComparer.METRIC_LABELS)).toLowerCase(Locale.ROOT);
        StringBuilder sent = new StringBuilder();
        for (ChatMessage m : messages) {
            if (m.content() != null) {
                sent.append(m.content()).append('\n');
            }
            m.toolCalls().forEach(c -> sent.append(c.arguments()).append('\n'));
        }
        String text = sent.toString().toLowerCase(Locale.ROOT);

        List<String> found = new ArrayList<>();
        for (String name : names) {
            String n = name.toLowerCase(Locale.ROOT);
            if (n.length() < MIN_LENGTH || word(n).matcher(fixed).find()) {
                continue;
            }
            if (word(n).matcher(text).find()) {
                found.add(name);
            }
        }
        return found;
    }

    private static Pattern word(String name) {
        return Pattern.compile("(?<![a-z0-9_$])" + Pattern.quote(name) + "(?![a-z0-9_$])");
    }

    private static String toolText() {
        StringBuilder sb = new StringBuilder();
        for (ToolSpec t : PlanTools.SPECS) {
            sb.append(t.name()).append(' ').append(t.description()).append(' ').append(t.parameters()).append('\n');
        }
        return sb.toString();
    }
}
