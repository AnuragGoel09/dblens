package dev.dblens.report;

import dev.dblens.analysis.AnalysisResult;
import dev.dblens.analysis.Evidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.NodeStats;
import dev.dblens.comparison.PlanComparison;
import dev.dblens.comparison.PlanComparison.FindingRef;
import dev.dblens.comparison.PlanComparison.MetricChange;
import dev.dblens.comparison.PlanComparison.NodeChange;
import dev.dblens.explain.Anonymizer;
import dev.dblens.plan.model.ParsedPlan;
import dev.dblens.plan.model.PlanMetrics;
import dev.dblens.plan.model.PlanNode;
import dev.dblens.recommendation.IndexRecommendation;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Renders an analysis or a before/after comparison as GitHub-flavoured Markdown, to paste into a pull
 * request, an issue or a ticket. Deterministic and free of Spring, so the same report can come from the
 * API, a command-line tool or a CI check. Values are shown as the plan reports them; missing ones are
 * "n/a", never zero. Optionally replaces table, column, index and alias names and literal values with
 * placeholders (table_1, col_2…), for sharing a report publicly.
 */
public final class MarkdownReport {

    /** Larger plans list only the first operations in the plan tree, with a note. */
    static final int MAX_TREE_NODES = 200;
    static final int MAX_EVIDENCE = 6;
    /** Details PostgreSQL reports in kilobytes. */
    private static final Set<String> KB_DETAILS = Set.of("Sort Space Used", "Peak Memory Usage");
    private static final Set<String> TREE_DETAILS = Set.of("Rows Removed by Filter", "Rows Removed by Index Recheck",
            "Rows Removed by Join Filter", "Sort Method", "Sort Space Used", "Sort Space Type", "Hash Batches",
            "Original Hash Batches", "Peak Memory Usage", "Workers Planned", "Workers Launched", "Heap Fetches");

    /**
     * @param title     heading for the report, e.g. the user's name for the analysis; null for a default
     * @param anonymize replace names and literal values with placeholders
     * @param version   DBLens version shown in the footer
     */
    public record Options(String title, boolean anonymize, String version) {}

    // ---- analysis ----

    public String analysis(ParsedPlan plan, AnalysisResult analysis, List<IndexRecommendation> recommendations, Options options) {
        Names names = Names.of(options.anonymize(), plan.root());
        StringBuilder md = new StringBuilder();
        md.append("## ").append(heading(options.title(), "DBLens analysis", names)).append("\n\n");
        if (options.anonymize()) {
            md.append("> Table, column and index names and literal values are replaced with placeholders.\n\n");
        }

        PlanMetrics m = PlanMetrics.of(plan);
        md.append("| Metric | Value |\n|---|---|\n");
        row(md, "Execution time", ms(m.executionTimeMs()));
        row(md, "Planning time", ms(m.planningTimeMs()));
        row(md, "Total cost (planner estimate)", num(m.totalCost()));
        row(md, "Rows returned", num(m.actualRows()));
        row(md, "Shared blocks hit / read", num(m.sharedHitBlocks()) + " / " + num(m.sharedReadBlocks()));
        row(md, "Temp blocks written (disk spill)", num(m.tempWrittenBlocks()));
        row(md, "Operations", String.valueOf(m.nodeCount()));
        md.append('\n');

        List<Finding> findings = analysis.findings();
        md.append("### Findings (").append(findings.size()).append(")\n\n");
        if (findings.isEmpty()) {
            md.append("No issues found by DBLens's rules.\n\n");
        }
        for (Finding f : findings) {
            md.append("- ").append(badge(f.severity().name())).append(" **").append(inline(names.text(f.title()))).append("**");
            if (!f.nodeIds().isEmpty()) {
                md.append(" (").append(String.join(", ", f.nodeIds())).append(')');
            }
            md.append("  \n  ").append(inline(names.text(f.explanation()))).append('\n');
            List<String> evidence = new ArrayList<>();
            for (Evidence e : f.evidence()) {
                if (evidence.size() < MAX_EVIDENCE) {
                    evidence.add(inline(e.label()) + ": " + value(e.value(), names));
                }
            }
            if (!evidence.isEmpty()) {
                md.append("  - Evidence: ").append(String.join("; ", evidence)).append('\n');
            }
            if (f.suggestedInvestigation() != null && !f.suggestedInvestigation().isBlank()) {
                md.append("  - Next: ").append(inline(names.text(f.suggestedInvestigation()))).append('\n');
            }
        }
        if (!findings.isEmpty()) {
            md.append('\n');
        }

        if (!recommendations.isEmpty()) {
            md.append("### Index recommendations (").append(recommendations.size()).append(")\n\n");
            for (IndexRecommendation r : recommendations) {
                md.append("```sql\n").append(names.sql(r)).append("\n```\n\n");
                md.append("- Why: ").append(inline(names.text(r.rationale(), r.columns()))).append('\n');
                md.append("- Trade-offs: ").append(inline(names.text(r.tradeOffs(), r.columns()))).append('\n');
                for (String c : r.caveats()) {
                    md.append("- Caveat: ").append(inline(names.text(c, r.columns()))).append('\n');
                }
                md.append("- Confidence: ").append(r.confidence().name().toLowerCase(Locale.ROOT)).append("\n\n");
            }
        }

        md.append("<details>\n<summary>Plan (").append(m.nodeCount()).append(" operations)</summary>\n\n```text\n");
        tree(md, plan.root(), 0, analysis.nodeStats(), names, new int[] {0});
        md.append("```\n\n</details>\n\n");
        footer(md, options, "Index suggestions are starting points: test them on a non-production copy first.");
        return md.toString();
    }

    // ---- comparison ----

    public String comparison(ParsedPlan before, AnalysisResult beforeAnalysis, ParsedPlan after, AnalysisResult afterAnalysis,
                             PlanComparison c, Options options) {
        Names names = Names.of(options.anonymize(), before.root(), after.root());
        StringBuilder md = new StringBuilder();
        md.append("## ").append(heading(options.title(), "DBLens comparison", names)).append("\n\n");
        md.append("**").append(inline(c.headline())).append("** (compared by ").append(inline(c.verdictBasis())).append(")\n\n");
        if (options.anonymize()) {
            md.append("> Table, column and index names and literal values are replaced with placeholders.\n\n");
        }

        md.append("| Metric | Before | After | Change |\n|---|---:|---:|---:|\n");
        for (MetricChange mc : c.metrics()) {
            String unit = mc.unit().equals("ms") ? " ms" : "";
            String change = mc.change() == null ? "n/a"
                    : (mc.changePercent() != null ? signed(mc.changePercent()) + "%" : signed(mc.change()))
                    + switch (mc.direction()) {
                        case IMPROVED -> " ✅";
                        case REGRESSED -> " ❌";
                        default -> "";
                    };
            md.append("| ").append(cell(mc.label())).append(" | ").append(mc.before() == null ? "n/a" : num(mc.before()) + unit)
                    .append(" | ").append(mc.after() == null ? "n/a" : num(mc.after()) + unit).append(" | ").append(change).append(" |\n");
        }
        md.append('\n');

        if (!c.warnings().isEmpty()) {
            for (String w : c.warnings()) {
                md.append("> ⚠️ ").append(inline(names.text(w))).append('\n');
            }
            md.append('\n');
        }

        md.append("### What changed in the plan (").append(c.nodeChanges().size()).append(")\n\n");
        if (c.nodeChanges().isEmpty()) {
            md.append("The plans have the same operations with no notable differences.\n\n");
        }
        for (NodeChange n : c.nodeChanges()) {
            String kind = switch (n.kind()) {
                case CHANGED -> "Changed";
                case ADDED -> "Added";
                case REMOVED -> "Removed";
            };
            md.append("- **").append(kind).append(":** ").append(inline(names.text(n.label())));
            if (!n.notes().isEmpty()) {
                md.append(" — ").append(inline(names.text(String.join("; ", n.notes()))));
            }
            md.append('\n');
        }
        if (!c.nodeChanges().isEmpty()) {
            md.append('\n');
        }

        md.append("### Findings\n\n");
        findingRefs(md, "Resolved", "✅", c.findings().resolved(), names);
        findingRefs(md, "New", "❌", c.findings().introduced(), names);
        findingRefs(md, "Still present", "•", c.findings().persisting(), names);
        md.append('\n');

        for (boolean isBefore : new boolean[] {true, false}) {
            ParsedPlan p = isBefore ? before : after;
            AnalysisResult a = isBefore ? beforeAnalysis : afterAnalysis;
            md.append("<details>\n<summary>").append(isBefore ? "Before" : "After").append(" plan (")
                    .append(PlanMetrics.of(p).nodeCount()).append(" operations)</summary>\n\n```text\n");
            tree(md, p.root(), 0, a.nodeStats(), names, new int[] {0});
            md.append("```\n\n</details>\n\n");
        }
        footer(md, options, "Each plan is a single run; repeat both before relying on a small difference.");
        return md.toString();
    }

    private static void findingRefs(StringBuilder md, String label, String mark, List<FindingRef> refs, Names names) {
        md.append("- **").append(label).append(" (").append(refs.size()).append("):**");
        if (refs.isEmpty()) {
            md.append(" none\n");
            return;
        }
        md.append('\n');
        for (FindingRef f : refs) {
            md.append("  - ").append(mark).append(' ').append(badge(f.severity())).append(' ').append(inline(names.text(f.title()))).append('\n');
        }
    }

    // ---- plan tree ----

    /** One line per operation, like EXPLAIN's text format, with measured values and key details. */
    private static void tree(StringBuilder md, PlanNode n, int depth, Map<String, NodeStats> stats, Names names, int[] count) {
        if (count[0] >= MAX_TREE_NODES) {
            if (count[0] == MAX_TREE_NODES) {
                md.append("  ".repeat(depth)).append("… (more operations not shown)\n");
                count[0]++;
            }
            return;
        }
        count[0]++;
        String indent = "  ".repeat(depth);
        md.append(indent).append(depth == 0 ? "" : "-> ").append(names.label(n)).append(' ').append('[').append(n.id()).append(']');
        if (n.estimates().totalCost() != null) {
            md.append("  (cost=").append(num(n.estimates().totalCost())).append(" rows=").append(num(n.estimates().planRows())).append(')');
        }
        if (n.actuals() != null) {
            md.append(" (actual");
            if (n.actuals().totalTimeMs() != null) {
                md.append(" time=").append(num(n.actuals().totalTimeMs())).append(" ms");
            }
            md.append(" rows=").append(num(n.actuals().rows())).append(" loops=").append(n.actuals().loops() == null ? "n/a" : n.actuals().loops()).append(')');
        }
        NodeStats s = stats.get(n.id());
        if (s != null && s.selfTimeMs() != null && s.timingPrecise()) {
            md.append(" self=").append(num(s.selfTimeMs())).append(" ms");
        }
        md.append('\n');
        String detailIndent = indent + (depth == 0 ? "  " : "     ");
        for (Map.Entry<String, Object> e : n.details().entrySet()) {
            String key = e.getKey();
            if (Anonymizer.CONDITION_KEYS.contains(key) || TREE_DETAILS.contains(key)) {
                Object v = e.getValue();
                String text = v instanceof List<?> list
                        ? String.join(", ", list.stream().map(x -> names.condition(String.valueOf(x))).toList())
                        : v instanceof Number num ? num(num.doubleValue()) + (KB_DETAILS.contains(key) ? " kB" : "")
                        : Anonymizer.CONDITION_KEYS.contains(key) ? names.condition(String.valueOf(v)) : String.valueOf(v);
                md.append(detailIndent).append(key).append(": ").append(text).append('\n');
            }
        }
        for (PlanNode c : n.children()) {
            tree(md, c, depth + 1, stats, names, count);
        }
    }

    // ---- helpers ----

    private static String heading(String title, String fallback, Names names) {
        String t = title == null || title.isBlank() ? fallback : title.strip();
        return inline(names.text(t.length() > 120 ? t.substring(0, 120) : t));
    }

    private static void footer(StringBuilder md, Options options, String note) {
        md.append("<sub>Generated by [DBLens](https://github.com/AnuragGoel09/dblens)")
                .append(options.version() == null ? "" : " " + options.version())
                .append(". DBLens never runs SQL. ").append(note).append("</sub>\n");
    }

    private static void row(StringBuilder md, String label, String value) {
        md.append("| ").append(cell(label)).append(" | ").append(cell(value)).append(" |\n");
    }

    private static String badge(String severity) {
        return switch (severity) {
            case "CRITICAL" -> "🔴 CRITICAL";
            case "WARNING" -> "🟠 WARNING";
            default -> "🔵 INFO";
        };
    }

    private static String value(Object v, Names names) {
        if (v instanceof Number n) {
            return num(n.doubleValue());
        }
        return v == null ? "n/a" : inline(names.text(String.valueOf(v)));
    }

    /** Keeps text on one line and stops it from breaking Markdown structure. */
    static String inline(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").replace("<", "&lt;").replace(">", "&gt;").strip();
    }

    static String cell(String s) {
        return inline(s).replace("|", "\\|");
    }

    private static String ms(Double v) {
        return v == null ? "n/a" : num(v) + " ms";
    }

    static String num(Number v) {
        if (v == null) {
            return "n/a";
        }
        DecimalFormat f = new DecimalFormat("#,##0.###", DecimalFormatSymbols.getInstance(Locale.ROOT));
        return f.format(v.doubleValue());
    }

    private static String signed(double v) {
        return (v > 0 ? "+" : "") + num(v);
    }
}
