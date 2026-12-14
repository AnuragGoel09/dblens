package dev.dblens.explain;

import dev.dblens.explain.Explanation.Statement;
import dev.dblens.explain.Explanation.Verification;
import java.util.List;

/**
 * The agent's checked answer.
 *
 * @param answer      the answer with real names restored
 * @param nodeIds     plan operations the answer is about (unknown ids removed)
 * @param hypotheses  what the model inferred but the plan can't confirm
 * @param followUps   questions the user might ask next
 * @param lookups     the lookups the model made, in order, described with real names
 * @param structured  false if the model didn't return the requested JSON; then nothing is marked verified
 */
public record AgentAnswer(
        String answer,
        boolean answerVerified,
        List<String> nodeIds,
        List<Statement> hypotheses,
        List<String> followUps,
        List<String> lookups,
        boolean structured,
        boolean anonymized,
        Verification verification,
        String provider,
        String model) {

    public AgentAnswer {
        nodeIds = List.copyOf(nodeIds);
        hypotheses = List.copyOf(hypotheses);
        followUps = List.copyOf(followUps);
        lookups = List.copyOf(lookups);
    }
}
