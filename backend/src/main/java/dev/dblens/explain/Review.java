package dev.dblens.explain;

import dev.dblens.explain.Explanation.Statement;
import dev.dblens.explain.Explanation.Verification;
import java.util.List;

/**
 * An AI second opinion on DBLens's own findings and index recommendations, after checking it against
 * the plan. The deterministic results stay the source of truth; this only adds a reviewer's view.
 *
 * @param findings   one opinion per finding the model reviewed, by finding index
 * @param indexes    one opinion per index recommendation the model reviewed
 * @param missed     possible problems the rules didn't flag (hypotheses, never verified)
 */
public record Review(
        String summary,
        List<FindingOpinion> findings,
        List<IndexOpinion> indexes,
        List<Statement> missed,
        boolean structured,
        boolean anonymized,
        Verification verification,
        String provider,
        String model) {

    public Review {
        findings = List.copyOf(findings);
        indexes = List.copyOf(indexes);
        missed = List.copyOf(missed);
    }

    /**
     * @param verdict  "agree", "disagree" or "unsure"
     * @param priority 1 = look at first; null if the model gave none
     */
    public record FindingOpinion(int index, String verdict, Integer priority, String reason, boolean verified,
                                 List<String> unverifiedNumbers) {

        public FindingOpinion {
            unverifiedNumbers = List.copyOf(unverifiedNumbers);
        }
    }

    /** @param verdict "keep", "change" or "skip"; {@code suggestion} only for "change" */
    public record IndexOpinion(int index, String verdict, String reason, boolean verified, List<String> unverifiedNumbers,
                               Suggestion suggestion) {

        public IndexOpinion {
            unverifiedNumbers = List.copyOf(unverifiedNumbers);
        }
    }

    /**
     * An alternative index the model proposed, with every name checked against the plan.
     *
     * @param sql     built by DBLens from the checked names, and only when every column is shown on the table in
     *                the plan; never executed
     * @param checked every table and column is confirmed by the plan
     */
    public record Suggestion(String table, boolean tableKnown, List<ColumnCatalog.Column> columns,
                             List<ColumnCatalog.Column> include, String sql, boolean checked) {

        public Suggestion {
            columns = List.copyOf(columns);
            include = List.copyOf(include);
        }
    }
}
