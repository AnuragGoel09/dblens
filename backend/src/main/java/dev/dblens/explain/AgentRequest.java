package dev.dblens.explain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One question to the "Ask the plan" agent. The server keeps no conversation: the browser sends the
 * earlier turns back with each question, and only the latest few are used.
 *
 * @param history   earlier questions and answers, oldest first
 * @param anonymize replace names and literal values before sending
 */
public record AgentRequest(List<Turn> history, String question, boolean anonymize) {

    public static final int MAX_QUESTION_CHARS = ExplanationRequest.MAX_QUESTION_CHARS;
    static final int MAX_TURNS = 8;
    static final int MAX_TURN_CHARS = 2_000;

    /** @param role "user" or "assistant" */
    public record Turn(String role, String content) {}

    public AgentRequest {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("Ask a question about the plan.");
        }
        question = question.strip();
        if (question.length() > MAX_QUESTION_CHARS) {
            throw new IllegalArgumentException("The question must be at most " + MAX_QUESTION_CHARS + " characters.");
        }
        List<Turn> kept = new ArrayList<>();
        if (history != null) {
            for (Turn t : history) {
                if (t == null || t.content() == null || t.content().isBlank() || t.role() == null) {
                    continue;
                }
                String role = t.role().strip().toLowerCase(Locale.ROOT);
                if (!role.equals("user") && !role.equals("assistant")) {
                    continue; // never let a client inject system or tool messages
                }
                String c = t.content().strip();
                kept.add(new Turn(role, c.length() > MAX_TURN_CHARS ? c.substring(0, MAX_TURN_CHARS) + "…" : c));
            }
        }
        history = List.copyOf(kept.size() > MAX_TURNS ? kept.subList(kept.size() - MAX_TURNS, kept.size()) : kept);
    }
}
