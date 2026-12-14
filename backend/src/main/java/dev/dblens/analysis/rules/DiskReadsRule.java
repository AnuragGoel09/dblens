package dev.dblens.analysis.rules;

import dev.dblens.analysis.AnalysisRule;
import dev.dblens.analysis.Confidence;
import dev.dblens.analysis.Evidence;
import dev.dblens.analysis.Finding;
import dev.dblens.analysis.PlanContext;
import dev.dblens.analysis.Severity;
import dev.dblens.plan.model.Buffers;
import dev.dblens.plan.model.PlanNode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Many shared blocks read from outside PostgreSQL's buffer cache. Needs BUFFERS. */
public final class DiskReadsRule implements AnalysisRule {

    @Override
    public String id() {
        return "high-disk-reads";
    }

    @Override
    public List<Finding> evaluate(PlanContext ctx) {
        Buffers total = ctx.plan().root().buffers();
        if (total == null || total.sharedRead() == null) {
            return List.of();
        }
        long read = total.sharedRead();
        long hit = total.sharedHit() == null ? 0 : total.sharedHit();
        double readShare = read + hit == 0 ? 0 : (double) read / (read + hit);
        long min = ctx.thresholds().diskReadMinBlocks();
        if (read < min && !(read >= min / 10 && readShare >= 0.5)) {
            return List.of();
        }

        List<PlanNode> topReaders = ctx.nodes().stream()
                .filter(n -> ctx.stats(n).selfSharedRead() != null && ctx.stats(n).selfSharedRead() > 0)
                .sorted(Comparator.comparingLong((PlanNode n) -> ctx.stats(n).selfSharedRead()).reversed())
                .limit(3)
                .toList();

        List<Evidence> evidence = new ArrayList<>();
        evidence.add(new Evidence(null, "Shared blocks read", read));
        evidence.add(new Evidence(null, "Shared blocks hit (cache)", hit));
        for (PlanNode n : topReaders) {
            evidence.add(new Evidence(n.id(), "Blocks read by " + Text.describe(n), ctx.stats(n).selfSharedRead()));
        }

        String explanation = String.format("The query read %s from outside PostgreSQL's buffer cache (%s of all blocks it "
                + "accessed)%s.", Text.blocks(read), Text.percent(readShare),
                topReaders.isEmpty() ? "" : ", mostly in " + Text.describe(topReaders.get(0)));
        String investigation = "Run the query again: if the reads turn into hits, the data simply wasn't cached yet. If they "
                + "don't, the data it needs doesn't fit in shared_buffers, or the query reads more than it needs. Look at the "
                + "scans listed, and enable track_io_timing to see how much time goes to I/O.";
        String limitations = "\"Read\" blocks may still come from the operating system's file cache, so they aren't "
                + "necessarily slow disk reads. The first run after a restart always reads from disk.";
        Severity severity = read >= min * 10 ? Severity.WARNING : Severity.INFO;
        return List.of(new Finding(id(), severity, Confidence.MEDIUM,
                String.format("%s read from outside the buffer cache", Text.blocks(read)),
                explanation, topReaders.stream().map(PlanNode::id).toList(), evidence, investigation, limitations));
    }
}
