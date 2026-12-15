package dev.dblens.analysis.rules;

import dev.dblens.analysis.AnalysisRule;
import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.Evidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.NodeStats;
import dev.dblens.analysis.PlanContext;
import dev.dblens.analysis.Severity;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.List;

/**
 * Sorts, hashes and aggregates that did not fit in {@code work_mem} and used temporary files.
 * Detected from PostgreSQL's own markers (Sort Space Type, Hash Batches, HashAgg Batches, Disk Usage)
 * or, failing those, from temporary blocks written by the node itself.
 */
public final class DiskSpillRule implements AnalysisRule {

    @Override
    public String id() {
        return "disk-spill";
    }

    @Override
    public List<Finding> evaluate(PlanContext ctx) {
        List<Finding> findings = new ArrayList<>();
        for (PlanNode node : ctx.nodes()) {
            if (isHashJoinWhoseHashSpilled(node)) {
                continue; // reported once, on its Hash child
            }
            Finding f = check(node, ctx.stats(node), ctx.thresholds().spillMinTempBlocks());
            if (f != null) {
                findings.add(f);
            }
        }
        return findings;
    }

    private Finding check(PlanNode node, NodeStats stats, long minTempBlocks) {
        String kind;
        List<Evidence> evidence = new ArrayList<>();
        String spaceType = Text.string(node, "Sort Space Type");
        Double hashBatches = Text.number(node, "Hash Batches");
        Double aggBatches = Text.number(node, "HashAgg Batches");
        Double diskUsage = Text.number(node, "Disk Usage");

        if ("Disk".equals(spaceType)) {
            kind = "sort";
            evidence.add(new Evidence(node.id(), "Sort method", Text.string(node, "Sort Method")));
            addIfPresent(evidence, node, "Sort space used (kB)", "Sort Space Used");
        } else if (hashBatches != null && hashBatches > 1) {
            kind = "hash";
            evidence.add(new Evidence(node.id(), "Hash batches", hashBatches.longValue()));
            addIfPresent(evidence, node, "Peak memory (kB)", "Peak Memory Usage");
        } else if ((aggBatches != null && aggBatches > 1) || (diskUsage != null && diskUsage > 0)) {
            kind = "aggregate";
            if (aggBatches != null) {
                evidence.add(new Evidence(node.id(), "HashAgg batches", aggBatches.longValue()));
            }
            addIfPresent(evidence, node, "Disk usage (kB)", "Disk Usage");
        } else if (stats.selfTempWritten() != null && stats.selfTempWritten() >= minTempBlocks) {
            // No marker from PostgreSQL, only temp blocks: below the minimum it is noise, not a finding.
            kind = "CTE Scan".equals(node.nodeType()) ? "cte" : "other";
        } else {
            return null;
        }
        if (stats.selfTempWritten() != null && stats.selfTempWritten() > 0) {
            evidence.add(new Evidence(node.id(), "Temp blocks written by this node", stats.selfTempWritten()));
        }

        String where = Text.describe(node);
        String what = switch (kind) {
            case "sort" -> "The sort didn't fit in work_mem and used an on-disk " + Text.string(node, "Sort Method") + ".";
            case "hash" -> String.format("The hash table didn't fit in work_mem, so it was split into %d batches written to temporary files.",
                    hashBatches.longValue());
            case "aggregate" -> "The hash aggregate didn't fit in work_mem and spilled groups to temporary files.";
            case "cte" -> "The CTE's result didn't fit in work_mem, so PostgreSQL stored it in temporary files, "
                    + Text.blocks(stats.selfTempWritten()) + ", and read it back from there.";
            default -> "This node wrote " + Text.blocks(stats.selfTempWritten()) + " of temporary files.";
        };
        String timing = stats.selfTimeMs() != null && stats.selfTimeShare() != null && stats.timingPrecise()
                ? String.format(" It takes %s, %s of execution time.", Text.ms(stats.selfTimeMs()), Text.percent(stats.selfTimeShare()))
                : "";

        String investigation = switch (kind) {
            case "sort" -> "Give this query more memory for sorting, for example SET LOCAL work_mem = '64MB' inside the "
                    + "transaction that runs it, and check that the sort switches to an in-memory method. Alternatively sort "
                    + "fewer rows (filter earlier, select fewer columns) or, for ORDER BY … LIMIT queries, use an index that "
                    + "already provides the order.";
            case "hash", "aggregate" -> "Give this query more memory, for example SET LOCAL work_mem = '64MB' inside the "
                    + "transaction (hash operations may use work_mem × hash_mem_multiplier), and check that the batch count "
                    + "drops to 1. Reducing the rows or columns going into the hash also helps.";
            case "cte" -> "Make the CTE smaller first: compute only the rows and columns the query uses (if a related "
                    + "finding says most of its rows are discarded, move those conditions into the CTE). If it really "
                    + "needs all of them, give this query more memory, for example SET LOCAL work_mem = '64MB' inside "
                    + "the transaction.";
            default -> "Check which part of this operation needs temporary storage; more work_mem often avoids it.";
        };
        String limitations = "work_mem is allocated per sort or hash operation, per connection. Raising it globally can "
                + "exhaust memory when many queries run at once, so prefer raising it only for the queries that need it. "
                + "A small spill may cost very little.";

        return new Finding(id(), Severity.WARNING, Confidence.HIGH,
                where + " spilled to disk", what + timing, List.of(node.id()), evidence, investigation, limitations);
    }

    private static boolean isHashJoinWhoseHashSpilled(PlanNode node) {
        if (!"Hash Join".equals(node.nodeType())) {
            return false;
        }
        return node.children().stream().anyMatch(c -> "Hash".equals(c.nodeType())
                && Text.number(c, "Hash Batches") != null && Text.number(c, "Hash Batches") > 1);
    }

    private static void addIfPresent(List<Evidence> evidence, PlanNode node, String label, String key) {
        Double v = Text.number(node, key);
        if (v != null) {
            evidence.add(new Evidence(node.id(), label, v.longValue()));
        }
    }
}
