package dev.dblens.plan.parser;

/**
 * The input could not be read as a PostgreSQL JSON execution plan. The message is written for the
 * person who pasted the plan and is safe to show to API clients.
 */
public class PlanParseException extends RuntimeException {

    /** Why parsing failed. */
    public enum Reason {
        EMPTY_INPUT,
        MALFORMED_JSON,
        NOT_A_PLAN,
        MULTIPLE_PLANS,
        INVALID_FIELD,
        TOO_LARGE
    }

    private final Reason reason;
    private final String path;

    public PlanParseException(Reason reason, String message) {
        this(reason, message, null);
    }

    public PlanParseException(Reason reason, String message, String path) {
        super(message);
        this.reason = reason;
        this.path = path;
    }

    public Reason reason() {
        return reason;
    }

    /** JSONPath-style location of the problem, e.g. {@code $[0].Plan.Plans[1]}, or null. */
    public String path() {
        return path;
    }
}
