package dev.dblens.analysis.rules;

import dev.dblens.plan.model.PlanNode;
import java.util.Locale;

/** Formatting shared by rules, so numbers read the same in every finding. */
final class Text {

    private Text() {}

    static String count(double n) {
        return String.format(Locale.ROOT, "%,d", Math.round(n));
    }

    static String ms(double ms) {
        if (ms >= 1000) {
            return String.format(Locale.ROOT, "%.2f s", ms / 1000);
        }
        return String.format(Locale.ROOT, ms < 10 ? "%.2f ms" : "%.1f ms", ms);
    }

    static String percent(double fraction) {
        return String.format(Locale.ROOT, "%.0f%%", fraction * 100);
    }

    static String ratio(double r) {
        return String.format(Locale.ROOT, r >= 10 ? "%.0f×" : "%.1f×", r);
    }

    /** 8 KiB blocks as a readable size. */
    static String blocks(long blocks) {
        double mb = blocks * 8 / 1024.0;
        return mb >= 1
                ? String.format(Locale.ROOT, "%,d blocks (%.1f MB)", blocks, mb)
                : String.format(Locale.ROOT, "%,d blocks (%d kB)", blocks, blocks * 8);
    }

    /** "Seq Scan on orders", "Index Scan using idx on orders", "Hash Join". */
    static String describe(PlanNode node) {
        StringBuilder sb = new StringBuilder(node.nodeType());
        if (node.indexName() != null) {
            sb.append(" using ").append(node.indexName());
        }
        if (node.relationName() != null) {
            sb.append(" on ").append(node.relationName());
        }
        return sb.toString();
    }

    static Double number(PlanNode node, String detailKey) {
        Object v = node.details().get(detailKey);
        return v instanceof Number n ? n.doubleValue() : null;
    }

    static String string(PlanNode node, String detailKey) {
        Object v = node.details().get(detailKey);
        return v instanceof String s ? s : null;
    }
}
