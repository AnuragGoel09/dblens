package dev.dblens.analysis;

import java.util.List;
import java.util.Map;

/**
 * Output of the deterministic analyzer.
 *
 * @param findings  sorted most severe first
 * @param nodeStats derived values per node id
 */
public record AnalysisResult(List<Finding> findings, Map<String, NodeStats> nodeStats) {

    public AnalysisResult {
        findings = List.copyOf(findings);
        nodeStats = Map.copyOf(nodeStats);
    }
}
