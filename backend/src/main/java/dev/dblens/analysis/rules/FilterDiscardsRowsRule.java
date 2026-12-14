package dev.dblens.analysis.rules;

import dev.dblens.analysis.AnalysisRule;
import dev.dblens.analysis.AnalyzerThresholds;
import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.Evidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.NodeStats;
import dev.dblens.analysis.PlanContext;
import dev.dblens.analysis.Severity;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Scans that read many rows only to discard most of them with a filter. Two rule ids: sequential
 * scans ({@code seq-scan-filter-discards-rows}) and index or bitmap scans whose index covers only part
 * of the condition ({@code index-scan-filter-discards-rows}).
 */
public final class FilterDiscardsRowsRule implements AnalysisRule {

    public static final String SEQ_SCAN_ID = "seq-scan-filter-discards-rows";
    public static final String INDEX_SCAN_ID = "index-scan-filter-discards-rows";

    private static final Set<String> INDEX_SCANS = Set.of("Index Scan", "Index Only Scan", "Bitmap Heap Scan");

    @Override
    public String id() {
        return SEQ_SCAN_ID;
    }

    @Override
    public List<Finding> evaluate(PlanContext ctx) {
        AnalyzerThresholds t = ctx.thresholds();
        List<Finding> findings = new ArrayList<>();
        for (PlanNode node : ctx.nodes()) {
            boolean seq = "Seq Scan".equals(node.nodeType());
            boolean index = INDEX_SCANS.contains(node.nodeType());
            Double removedPerLoop = Text.number(node, "Rows Removed by Filter");
            if ((!seq && !index) || removedPerLoop == null || node.actuals() == null
                    || node.actuals().rows() == null || node.actuals().loops() == null) {
                continue;
            }
            long loops = node.actuals().loops();
            double kept = node.actuals().rows() * loops;
            double removed = removedPerLoop * loops;
            double scanned = kept + removed;
            if (scanned < t.filterMinScannedRows() || removed / scanned < t.filterDiscardRatio()) {
                continue;
            }
            findings.add(seq ? seqScan(node, ctx.stats(node), kept, removed, scanned, t)
                    : indexScan(node, ctx.stats(node), kept, removed, scanned, t));
        }
        return findings;
    }

    private Finding seqScan(PlanNode node, NodeStats stats, double kept, double removed, double scanned,
                            AnalyzerThresholds t) {
        String relation = node.relationName();
        String filter = Text.string(node, "Filter");
        boolean significant = scanned >= 100_000 || share(stats) >= 0.2;
        String explanation = String.format(
                "The sequential scan reads %s rows of %s and the filter discards %s of them (%s), returning %s.",
                Text.count(scanned), relation, Text.count(removed), Text.percent(removed / scanned), Text.count(kept))
                + timeSentence(stats);
        String investigation = "If this query runs often, an index on the filtered column(s) would let PostgreSQL "
                + "read only the matching rows. See the index recommendation, and check the existing indexes on "
                + relation + " first (\\d " + relation + " in psql).";
        String limitations = "A sequential scan is often the right plan: for small tables, when a large share of rows "
                + "match, or for occasional reporting queries. DBLens cannot see the table size, its existing indexes "
                + "or how often this query runs.";
        return new Finding(SEQ_SCAN_ID, significant ? Severity.WARNING : Severity.INFO, Confidence.MEDIUM,
                String.format("Sequential scan on %s reads %s rows to return %s", relation, Text.count(scanned), Text.count(kept)),
                explanation, List.of(node.id()), evidence(node, stats, kept, removed, scanned, filter),
                investigation, limitations);
    }

    private Finding indexScan(PlanNode node, NodeStats stats, double kept, double removed, double scanned,
                              AnalyzerThresholds t) {
        String filter = Text.string(node, "Filter");
        String cond = Text.string(node, "Index Cond") != null ? Text.string(node, "Index Cond") : Text.string(node, "Recheck Cond");
        boolean significant = share(stats) >= 0.2;
        String explanation = String.format(
                "%s finds %s candidate rows with the index condition%s, but the filter %s then discards %s of them (%s).",
                Text.describe(node), Text.count(scanned), cond != null ? " " + cond : "",
                filter != null ? filter : "", Text.count(removed), Text.percent(removed / scanned))
                + timeSentence(stats);
        String investigation = "A multicolumn index that also contains the filtered column(s) would let PostgreSQL "
                + "skip the rows it currently fetches and throws away. See the index recommendation.";
        String limitations = "Worth acting on only if this query is frequent or slow. Each extra index adds write "
                + "overhead, and DBLens cannot see which other queries rely on the existing index.";
        List<Evidence> evidence = evidence(node, stats, kept, removed, scanned, filter);
        if (cond != null) {
            evidence.add(1, new Evidence(node.id(), "Index condition", cond));
        }
        return new Finding(INDEX_SCAN_ID, significant ? Severity.WARNING : Severity.INFO, Confidence.MEDIUM,
                String.format("%s discards %s of the rows it fetches", Text.describe(node), Text.percent(removed / scanned)),
                explanation, List.of(node.id()), evidence, investigation, limitations);
    }

    private static List<Evidence> evidence(PlanNode node, NodeStats stats, double kept, double removed,
                                           double scanned, String filter) {
        List<Evidence> evidence = new ArrayList<>();
        if (filter != null) {
            evidence.add(new Evidence(node.id(), "Filter", filter));
        }
        evidence.add(new Evidence(node.id(), "Rows read", Math.round(scanned)));
        evidence.add(new Evidence(node.id(), "Rows removed by filter", Math.round(removed)));
        evidence.add(new Evidence(node.id(), "Rows returned", Math.round(kept)));
        if (stats.selfTimeMs() != null) {
            evidence.add(new Evidence(node.id(), "Self time (ms)", round(stats.selfTimeMs())));
        }
        return evidence;
    }

    private static String timeSentence(NodeStats stats) {
        if (stats.selfTimeMs() == null || stats.selfTimeShare() == null || !stats.timingPrecise()) {
            return "";
        }
        return String.format(" It takes %s, %s of execution time.", Text.ms(stats.selfTimeMs()),
                Text.percent(stats.selfTimeShare()));
    }

    private static double share(NodeStats stats) {
        return stats.selfTimeShare() == null || !stats.timingPrecise() ? 0 : stats.selfTimeShare();
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
