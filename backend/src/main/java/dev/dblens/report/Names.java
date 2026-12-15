package dev.dblens.report;

import dev.dblens.explain.Anonymizer;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.recommendation.IndexRecommendation;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/** Real names, or placeholders from one {@link Anonymizer} shared by every plan in the report. */
final class Names {

    private final Anonymizer anon;
    private final Set<String> columns;

    private Names(Anonymizer anon, Set<String> columns) {
        this.anon = anon;
        this.columns = columns;
    }

    static Names of(boolean anonymize, PlanNode... roots) {
        if (!anonymize) {
            return new Names(Anonymizer.disabled(), Set.of());
        }
        Anonymizer a = Anonymizer.forPlans(roots);
        return new Names(a, a.columnNames());
    }

    /** Free text: structural names, conditions, and (when anonymizing) every column the plan mentions. */
    String text(String text) {
        return text == null ? null : anon.text(text, columns);
    }

    String text(String text, Collection<String> extraColumns) {
        if (text == null) {
            return null;
        }
        if (!anon.enabled()) {
            return text;
        }
        java.util.Set<String> all = new java.util.HashSet<>(columns);
        all.addAll(extraColumns);
        return anon.text(text, all);
    }

    String condition(String text) {
        return anon.condition(text);
    }

    /** "Seq Scan on orders o", "Index Scan using idx on orders", with names replaced if anonymizing. */
    String label(PlanNode n) {
        StringBuilder sb = new StringBuilder(n.nodeType());
        if (n.indexName() != null) {
            sb.append(" using ").append(anon.index(n.indexName()));
        }
        if (n.relationName() != null) {
            sb.append(" on ").append(anon.relation(n.relationName()));
            if (n.alias() != null && !n.alias().equals(n.relationName())) {
                sb.append(' ').append(anon.alias(n.alias()));
            }
        }
        return sb.toString();
    }

    /** The recommendation's SQL, rebuilt from placeholders when anonymizing (its index name embeds real names). */
    String sql(IndexRecommendation r) {
        if (!anon.enabled()) {
            return r.sql();
        }
        List<String> cols = r.columns().stream().map(anon::column).toList();
        return "CREATE INDEX CONCURRENTLY index_suggested ON " + anon.relation(r.relation()) + " (" + String.join(", ", cols) + ");";
    }
}
