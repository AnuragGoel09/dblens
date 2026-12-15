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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A materialized CTE that computes many rows of which the query uses only a few.
 *
 * <p>When a CTE is materialized (always before PostgreSQL 12; from 12 on, when it is referenced more
 * than once or declared MATERIALIZED), PostgreSQL computes its whole result once and conditions from
 * the rest of the query are applied only afterwards, on each CTE Scan. The plan shows this as a CTE
 * whose rows are mostly removed by the scans' filters or by the join each scan feeds.
 *
 * <p>Rows used are counted conservatively: a scan uses at most the rows its filter keeps, and when
 * it feeds a join (directly or through a Hash), at most the rows that join produces, since each join
 * output row uses at most one row from that side. The finding therefore says "at most".
 */
public final class CteMostlyUnusedRule implements AnalysisRule {

    @Override
    public String id() {
        return "cte-mostly-unused";
    }

    @Override
    public List<Finding> evaluate(PlanContext ctx) {
        AnalyzerThresholds t = ctx.thresholds();
        List<Finding> findings = new ArrayList<>();
        for (PlanNode def : ctx.nodes()) {
            String sub = def.subplanName();
            if (!"InitPlan".equals(def.parentRelationship()) || sub == null || !sub.startsWith("CTE ")) {
                continue;
            }
            Finding f = check(def, sub.substring(4), ctx, t);
            if (f != null) {
                findings.add(f);
            }
        }
        return findings;
    }

    private Finding check(PlanNode def, String name, PlanContext ctx, AnalyzerThresholds t) {
        Double produced = totalRows(def);
        List<PlanNode> scans = ctx.cteScans(name);
        if (produced == null || produced < t.cteMinRows() || scans.isEmpty()) {
            return null;
        }
        double used = 0;
        List<Evidence> evidence = new ArrayList<>();
        evidence.add(new Evidence(def.id(), "Rows computed by the CTE", Math.round(produced)));
        Set<String> conditions = new LinkedHashSet<>();
        for (PlanNode scan : scans) {
            Double kept = totalRows(scan);
            if (kept == null) {
                return null; // a scan without actuals: the plan doesn't show how much was used
            }
            double scanUsed = kept;
            String filter = Text.string(scan, "Filter");
            if (filter != null) {
                conditions.add(filter);
            }
            PlanNode join = consumingJoin(scan, ctx);
            if (join != null) {
                Double joinRows = totalRows(join);
                if (joinRows != null) {
                    scanUsed = Math.min(scanUsed, joinRows);
                }
                String joinCond = joinCondition(join);
                if (joinCond != null) {
                    conditions.add(joinCond);
                }
            }
            used += scanUsed;
            evidence.add(new Evidence(scan.id(), "Rows used from " + label(scan) + " (at most)", Math.round(scanUsed)));
        }
        if (used > produced * t.cteMaxUsedShare()) {
            return null;
        }
        used = Math.min(used, produced); // several scans may use the same row; never claim more than exist

        NodeStats defStats = ctx.stats(def);
        Double cteTime = defStats.inclusiveTimeMs();
        Double exec = ctx.plan().executionTimeMs();
        Double share = cteTime != null && exec != null && exec > 0 ? Math.min(1.0, cteTime / exec) : null;
        if (cteTime != null) {
            evidence.add(new Evidence(def.id(), "Time to compute the CTE (ms)", Math.round(cteTime * 1000) / 1000.0));
        }
        for (String c : conditions) {
            evidence.add(new Evidence(null, "Applied after the CTE", c));
        }

        String reads = scans.size() == 1 ? "reads it once" : "reads it " + scans.size() + " times";
        String timing = cteTime != null && share != null
                ? String.format(" Computing it takes %s, %s of execution time.", Text.ms(cteTime), Text.percent(share))
                : "";
        String explanation = String.format(
                "The CTE %s is materialized: PostgreSQL computes all %s of its rows, then the query %s and keeps at most "
                        + "%s of them. The conditions that discard the rest are applied after the CTE is computed, so the "
                        + "work for those rows is wasted.%s",
                name, Text.count(produced), reads, Text.count(used), timing);

        String investigation = "Apply the conditions inside the CTE so it only computes the rows the query needs. For "
                + "a CTE joined to the outer query on a key, either add that key condition to the CTE (for example "
                + "WHERE key = (SELECT … ) when the outer query looks up one row), or replace each reference with a "
                + "LEFT JOIN LATERAL (subquery … WHERE key = outer.key) ON true, which can use an index on the key. "
                + "Conditions that differ per reference (such as a tag or type filter) can move into the WHERE of each "
                + "LATERAL subquery. On PostgreSQL 12+, AS NOT MATERIALIZED lets the planner push simple conditions "
                + "into the CTE, at the cost of computing it once per reference.";
        String limitations = "DBLens sees the plan, not the SQL. It cannot tell whether the CTE must stay materialized, "
                + "for example because it modifies data, calls volatile functions or is deliberately used as an "
                + "optimization fence. Rows used is an upper bound: a join's output rows can include rows that did "
                + "not come from the CTE.";

        Severity severity = share != null && share >= t.significantTimeShare() ? Severity.WARNING : Severity.INFO;
        String title = String.format("CTE %s computes %s rows, but the query uses at most %s",
                name, Text.count(produced), Text.count(used));
        List<String> nodeIds = new ArrayList<>();
        nodeIds.add(def.id());
        scans.forEach(s -> nodeIds.add(s.id()));
        return new Finding(id(), severity, Confidence.MEDIUM, title, explanation, nodeIds, evidence,
                investigation, limitations);
    }

    /** The join that consumes this scan's rows: its parent, or its grandparent through a Hash. */
    private static PlanNode consumingJoin(PlanNode scan, PlanContext ctx) {
        PlanNode parent = ctx.parent(scan);
        if (parent != null && "Hash".equals(parent.nodeType())) {
            parent = ctx.parent(parent);
        }
        if (parent == null) {
            return null;
        }
        String type = parent.nodeType();
        return type.equals("Nested Loop") || type.equals("Hash Join") || type.equals("Merge Join") ? parent : null;
    }

    private static String joinCondition(PlanNode join) {
        for (String key : List.of("Join Filter", "Hash Cond", "Merge Cond")) {
            String v = Text.string(join, key);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    private static String label(PlanNode scan) {
        return scan.alias() != null ? scan.alias() : scan.id();
    }

    private static Double totalRows(PlanNode node) {
        if (node.actuals() == null || node.actuals().rows() == null || node.actuals().loops() == null) {
            return null;
        }
        return (double) node.actuals().rows() * node.actuals().loops();
    }
}
