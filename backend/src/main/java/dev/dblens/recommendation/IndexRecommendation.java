package dev.dblens.recommendation;

import dev.dblens.analysis.Confidence;
import java.util.List;

/**
 * A suggested index. DBLens never executes {@link #sql()}: it is text for a person to review, test
 * and run themselves.
 *
 * @param id         stable within one analysis, e.g. "rec-1"
 * @param relation   table the index is for
 * @param columns    index columns, in order (equality columns first, then at most one range column)
 * @param sql        a CREATE INDEX CONCURRENTLY statement
 * @param rationale  why this index, tied to the plan evidence
 * @param tradeOffs  costs of adding it
 * @param caveats    what DBLens cannot see and should be checked first
 * @param basedOn    rule ids of the findings this comes from
 * @param nodeIds    plan nodes it would help
 */
public record IndexRecommendation(
        String id,
        String relation,
        List<String> columns,
        String sql,
        String rationale,
        String tradeOffs,
        List<String> caveats,
        Confidence confidence,
        List<String> basedOn,
        List<String> nodeIds) {

    public IndexRecommendation {
        columns = List.copyOf(columns);
        caveats = List.copyOf(caveats);
        basedOn = List.copyOf(basedOn);
        nodeIds = List.copyOf(nodeIds);
    }
}
