package dev.dblens.explain;

/**
 * What to explain: the whole plan, one operation, one finding, or one index recommendation.
 *
 * @param nodeId              for NODE: the plan node id (e.g. "n3")
 * @param findingIndex        for FINDING: index into the analysis's findings list
 * @param recommendationIndex for RECOMMENDATION: index into the index recommendations list
 */
public record ExplanationScope(Kind kind, String nodeId, Integer findingIndex, Integer recommendationIndex) {

    public enum Kind { PLAN, NODE, FINDING, RECOMMENDATION }

    public static ExplanationScope plan() {
        return new ExplanationScope(Kind.PLAN, null, null, null);
    }

    public static ExplanationScope node(String nodeId) {
        return new ExplanationScope(Kind.NODE, nodeId, null, null);
    }

    public static ExplanationScope finding(int index) {
        return new ExplanationScope(Kind.FINDING, null, index, null);
    }

    public static ExplanationScope recommendation(int index) {
        return new ExplanationScope(Kind.RECOMMENDATION, null, null, index);
    }
}
