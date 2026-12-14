package dev.dblens.explain;

/**
 * @param question  optional follow-up question from the user (at most 1,000 characters)
 * @param anonymize replace schema, table, column, index names and literal values before sending
 */
public record ExplanationRequest(ExplanationScope scope, String question, boolean anonymize) {

    public static final int MAX_QUESTION_CHARS = 1_000;

    public ExplanationRequest {
        if (scope == null) {
            scope = ExplanationScope.plan();
        }
        if (question != null) {
            question = question.strip();
            if (question.isEmpty()) {
                question = null;
            } else if (question.length() > MAX_QUESTION_CHARS) {
                throw new IllegalArgumentException("The question must be at most " + MAX_QUESTION_CHARS + " characters.");
            }
        }
    }
}
