package dev.dblens.explain;

import java.util.List;

/**
 * A model's explanation after parsing, restoring real names and checking every number against the plan.
 *
 * @param structured   false if the model didn't return the requested JSON; then {@code summary} holds
 *                     its raw text and nothing is marked verified
 * @param anonymized   names were replaced with placeholders before sending
 * @param verification overall result of checking numbers and node references
 */
public record Explanation(
        String summary,
        List<Statement> facts,
        List<Statement> hypotheses,
        List<String> nextSteps,
        boolean structured,
        boolean anonymized,
        Verification verification,
        String provider,
        String model) {

    public Explanation {
        facts = List.copyOf(facts);
        hypotheses = List.copyOf(hypotheses);
        nextSteps = List.copyOf(nextSteps);
    }

    /**
     * @param verified          every number in the text was found in the plan context
     * @param unverifiedNumbers numbers in the text that DBLens could not find in the plan
     */
    public record Statement(String text, List<String> nodeIds, boolean verified, List<String> unverifiedNumbers) {

        public Statement {
            nodeIds = List.copyOf(nodeIds);
            unverifiedNumbers = List.copyOf(unverifiedNumbers);
        }
    }

    /**
     * @param allNumbersVerified true if the summary, facts and hypotheses contain no unsupported numbers
     * @param unverifiedNumbers  every unsupported number, for a single warning in the UI
     * @param unknownNodeIds     node ids the model cited that don't exist in the plan (dropped from statements)
     */
    public record Verification(boolean allNumbersVerified, List<String> unverifiedNumbers, List<String> unknownNodeIds) {

        public Verification {
            unverifiedNumbers = List.copyOf(unverifiedNumbers);
            unknownNodeIds = List.copyOf(unknownNodeIds);
        }
    }
}
