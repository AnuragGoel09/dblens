package dev.dblens.explain.llm;

/**
 * A provider call failed. Messages are safe to show to users: they never contain the API key, the
 * prompt or the provider's raw response body.
 */
public class LlmException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Kind {
        /** The key is missing, invalid or lacks access to the model. */
        AUTHENTICATION,
        /** The provider's rate limit or quota was hit. */
        RATE_LIMITED,
        /** No answer within the timeout. */
        TIMEOUT,
        /** The provider is unreachable or returned a server error. */
        UNAVAILABLE,
        /** The provider answered with something DBLens could not use. */
        BAD_RESPONSE,
        /** The request itself is invalid: unknown model, endpoint not allowed, missing settings. */
        CONFIGURATION
    }

    private final Kind kind;
    private final Integer retryAfterSeconds;

    public LlmException(Kind kind, String message) {
        this(kind, message, (Integer) null);
    }

    public LlmException(Kind kind, String message, Integer retryAfterSeconds) {
        super(message);
        this.kind = kind;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public LlmException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.retryAfterSeconds = null;
    }

    public Kind kind() {
        return kind;
    }

    /** For RATE_LIMITED: how long the provider asked to wait, if it said. */
    public Integer retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
