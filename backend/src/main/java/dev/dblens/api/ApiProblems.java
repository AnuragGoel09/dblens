package dev.dblens.api;

import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Builds RFC 9457 Problem Details with a stable machine-readable {@code code}.
 */
public final class ApiProblems {

    private static final String TYPE_BASE = "https://dblens.dev/errors/";

    private ApiProblems() {}

    public static ProblemDetail of(HttpStatus status, String code, String title, String detail) {
        return of(status, code, title, detail, List.of());
    }

    public static ProblemDetail of(HttpStatus status, String code, String title, String detail,
                                   List<FieldError> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + code.toLowerCase().replace('_', '-')));
        problem.setTitle(title);
        problem.setProperty("code", code);
        problem.setProperty("errors", errors);
        return problem;
    }

    public record FieldError(String field, String message) {}
}
