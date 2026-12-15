package dev.dblens.api;

import com.fasterxml.jackson.core.exc.StreamConstraintsException;
import dev.dblens.explain.llm.LlmException;
import dev.dblens.plan.parser.PlanParseException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Maps exceptions to Problem Details. Messages are written for API users; stack traces and
 * internal exception messages are never returned.
 *
 * <p>Runs before Spring Boot's own Problem Details handler (spring.mvc.problemdetails), which would otherwise
 * answer validation, unreadable-body and method errors itself, without DBLens's {@code code} field.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail handleValidation(MethodArgumentNotValidException e) {
        List<ApiProblems.FieldError> errors = e.getBindingResult().getFieldErrors().stream()
                .map(fe -> new ApiProblems.FieldError(fe.getField(), fe.getDefaultMessage()))
                .toList();
        return ApiProblems.of(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid request",
                "One or more fields are invalid.", errors);
    }

    @ExceptionHandler(PlanParseException.class)
    ProblemDetail handlePlanParse(PlanParseException e) {
        ProblemDetail problem = ApiProblems.of(HttpStatus.UNPROCESSABLE_ENTITY, "UNPARSEABLE_PLAN",
                "Unreadable execution plan", e.getMessage());
        problem.setProperty("reason", e.reason().name());
        if (e.path() != null) {
            problem.setProperty("path", e.path());
        }
        return problem;
    }

    /** AI provider failures. Messages come from LlmException and never contain keys, prompts or provider bodies. */
    @ExceptionHandler(LlmException.class)
    ProblemDetail handleLlm(LlmException e) {
        HttpStatus status = switch (e.kind()) {
            case CONFIGURATION, AUTHENTICATION -> HttpStatus.BAD_REQUEST;
            case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
            case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case UNAVAILABLE, BAD_RESPONSE -> HttpStatus.BAD_GATEWAY;
        };
        String code = switch (e.kind()) {
            case CONFIGURATION -> "AI_CONFIGURATION";
            case AUTHENTICATION -> "AI_AUTHENTICATION";
            case RATE_LIMITED -> "AI_RATE_LIMITED";
            case TIMEOUT -> "AI_TIMEOUT";
            case UNAVAILABLE, BAD_RESPONSE -> "AI_PROVIDER_ERROR";
        };
        ProblemDetail problem = ApiProblems.of(status, code, "AI request failed", e.getMessage());
        problem.setProperty("reason", e.kind().name());
        return problem;
    }

    @ExceptionHandler(AiController.DemoLimitException.class)
    ProblemDetail handleDemoLimit(AiController.DemoLimitException e) {
        return ApiProblems.of(HttpStatus.TOO_MANY_REQUESTS, "DEMO_LIMIT_REACHED", "Free AI limit reached", e.getMessage());
    }

    /** Invalid input detected by the domain (unknown node, finding index, overlong question). */
    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail handleIllegalArgument(IllegalArgumentException e) {
        return ApiProblems.of(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Invalid request", e.getMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail handleUnreadable(HttpMessageNotReadableException e) {
        if (hasCause(e, StreamConstraintsException.class)) {
            return ApiProblems.of(HttpStatus.BAD_REQUEST, "JSON_TOO_COMPLEX", "JSON too complex",
                    "The JSON document exceeds the allowed nesting depth or size.");
        }
        return ApiProblems.of(HttpStatus.BAD_REQUEST, "MALFORMED_JSON", "Malformed JSON",
                "The request body is not valid JSON.");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ProblemDetail handleMediaType(HttpMediaTypeNotSupportedException e) {
        return ApiProblems.of(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                "Unsupported media type", "Send the request body as application/json.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ProblemDetail handleMethod(HttpRequestMethodNotSupportedException e) {
        return ApiProblems.of(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED",
                "Method not allowed", "This endpoint does not support " + e.getMethod() + ".");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail handleNotFound(NoResourceFoundException e) {
        return ApiProblems.of(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found",
                "No endpoint exists at this path.");
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception e) {
        if (e instanceof ErrorResponse springError) {
            // Other Spring MVC client errors (e.g. 406). Keep their status, use our generic shape.
            HttpStatus status = HttpStatus.resolve(springError.getStatusCode().value());
            if (status != null && status.is4xxClientError()) {
                return ApiProblems.of(status, status.name(), status.getReasonPhrase(),
                        "The request could not be processed.");
            }
        }
        log.error("Unhandled exception", e);
        return ApiProblems.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "Internal error", "An unexpected error occurred.");
    }

    private static boolean hasCause(Throwable t, Class<? extends Throwable> type) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (type.isInstance(c)) {
                return true;
            }
        }
        return false;
    }
}
