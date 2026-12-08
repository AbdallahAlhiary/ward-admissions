package io.github.abdallahalhiary.wardadmissions.platform.web;

import io.github.abdallahalhiary.wardadmissions.auth.application.AuthenticationFailedException;
import io.github.abdallahalhiary.wardadmissions.auth.application.LoginThrottledException;
import io.github.abdallahalhiary.wardadmissions.platform.persistence.PostgresErrors;
import io.github.abdallahalhiary.wardadmissions.shared.application.StorageUnavailableException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.AccessDeniedException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.DomainException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps every error to a problem response. The core's exceptions already carry a stable code and a message written to
 * be shown; anything unexpected becomes a generic 500 whose details go only to the log.
 *
 * <table>
 *   <tr><th>Error</th><th>Status</th></tr>
 *   <tr><td>malformed input ({@code VALIDATION_FAILED}, unreadable JSON, wrong types)</td><td>400</td></tr>
 *   <tr><td>sign-in failed ({@code AUTHENTICATION_FAILED})</td><td>401</td></tr>
 *   <tr><td>{@code ACCESS_DENIED}</td><td>403</td></tr>
 *   <tr><td>{@code *_NOT_FOUND}</td><td>404</td></tr>
 *   <tr><td>business rules ({@code BED_OCCUPIED}, {@code PATIENT_ALREADY_ADMITTED}, ...), {@code STALE_VERSION},
 *       {@code BUSY} (with Retry-After)</td><td>409</td></tr>
 *   <tr><td>{@code IDEMPOTENCY_KEY_REUSED}</td><td>422</td></tr>
 *   <tr><td>{@code LOGIN_THROTTLED} (with Retry-After)</td><td>429</td></tr>
 *   <tr><td>{@code STORAGE_UNAVAILABLE} (with Retry-After)</td><td>503</td></tr>
 * </table>
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(DomainException.class)
    ResponseEntity<ProblemDetail> domain(DomainException e, HttpServletRequest request) {
        HttpStatus status;
        Duration retryAfter = null;
        switch (e) {
            case ValidationException v -> status = HttpStatus.BAD_REQUEST;
            case AuthenticationFailedException a -> status = HttpStatus.UNAUTHORIZED;
            case AccessDeniedException a -> status = HttpStatus.FORBIDDEN;
            case NotFoundException n -> status = HttpStatus.NOT_FOUND;
            case BusinessRuleException b -> status = HttpStatus.CONFLICT;
            case LoginThrottledException t -> {
                status = HttpStatus.TOO_MANY_REQUESTS;
                retryAfter = t.retryAfter();
            }
            case ConflictException c
            when c.reason() == ConflictException.Reason.IDEMPOTENCY_KEY_REUSED ->
                status = HttpStatus.UNPROCESSABLE_CONTENT;
            case ConflictException c
            when c.reason() == ConflictException.Reason.BUSY -> {
                status = HttpStatus.CONFLICT;
                retryAfter = Duration.ofSeconds(1);
            }
            case ConflictException c -> status = HttpStatus.CONFLICT;
            default -> status = HttpStatus.UNPROCESSABLE_CONTENT;
        }
        ProblemDetail problem = Problems.of(status, e.code(), e.getMessage(), request);
        if (e instanceof ValidationException v) {
            problem.setProperty(
                    "errors",
                    v.violations().stream()
                            .map(x -> Map.of("field", x.field(), "message", x.message()))
                            .toList());
        }
        return respond(problem, retryAfter);
    }

    @ExceptionHandler(StorageUnavailableException.class)
    ResponseEntity<ProblemDetail> storage(StorageUnavailableException e, HttpServletRequest request) {
        log.warn(
                "database unavailable: {}",
                e.getCause() == null ? e.toString() : e.getCause().toString());
        return respond(
                Problems.of(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "STORAGE_UNAVAILABLE",
                        "The service cannot reach its database. Nothing was changed; try again shortly.",
                        request),
                Duration.ofSeconds(5));
    }

    /** Database errors outside a use case (for example in a report query): same mapping as inside one. */
    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> data(RuntimeException e, HttpServletRequest request) {
        RuntimeException translated = PostgresErrors.translate(e);
        if (translated instanceof StorageUnavailableException s) {
            return storage(s, request);
        }
        if (translated instanceof DomainException d) {
            return domain(d, request);
        }
        return unexpected(e, request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception e, HttpServletRequest request) {
        log.error("unhandled error", e);
        return respond(
                Problems.of(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "INTERNAL_ERROR",
                        "Something went wrong on the server. Quote the request id if you report it.",
                        request),
                null);
    }

    /** Spring MVC's own errors (bad JSON, wrong method, missing header...): keep its status, add our fields. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        HttpServletRequest servlet = ((ServletWebRequest) request).getRequest();
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        String code = switch (status) {
            case BAD_REQUEST -> "VALIDATION_FAILED";
            case NOT_FOUND -> "NOT_FOUND";
            case METHOD_NOT_ALLOWED -> "METHOD_NOT_ALLOWED";
            case UNSUPPORTED_MEDIA_TYPE -> "UNSUPPORTED_MEDIA_TYPE";
            case NOT_ACCEPTABLE -> "NOT_ACCEPTABLE";
            case CONTENT_TOO_LARGE -> "CONTENT_TOO_LARGE";
            default -> status.is5xxServerError() ? "INTERNAL_ERROR" : "REQUEST_REJECTED";
        };
        String detail = switch (status) {
            case BAD_REQUEST -> "The request is malformed.";
            case NOT_FOUND -> "No such resource.";
            default -> status.getReasonPhrase();
        };
        if (status.is5xxServerError()) {
            log.error("request failed in Spring MVC", ex);
        }
        ProblemDetail problem = Problems.of(status, code, detail, servlet);
        List<Map<String, String>> errors = fieldErrors(ex);
        if (!errors.isEmpty()) {
            problem.setDetail("Some fields are invalid.");
            problem.setProperty("errors", errors);
        }
        HttpHeaders out = new HttpHeaders();
        if (headers != null) {
            out.putAll(headers);
        }
        return ResponseEntity.status(status).headers(out).body(problem);
    }

    private static List<Map<String, String>> fieldErrors(Exception ex) {
        if (ex instanceof MethodArgumentNotValidException invalid) {
            return invalid.getBindingResult().getFieldErrors().stream()
                    .map(ApiExceptionHandler::describe)
                    .toList();
        }
        if (ex instanceof HandlerMethodValidationException invalid) {
            return invalid.getParameterValidationResults().stream()
                    .flatMap(r -> r.getResolvableErrors().stream()
                            .map(err -> Map.of(
                                    "field",
                                    r.getMethodParameter().getParameterName() == null
                                            ? "parameter"
                                            : r.getMethodParameter().getParameterName(),
                                    "message",
                                    String.valueOf(err.getDefaultMessage()))))
                    .toList();
        }
        return List.of();
    }

    private static Map<String, String> describe(FieldError error) {
        return Map.of("field", error.getField(), "message", String.valueOf(error.getDefaultMessage()));
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem, Duration retryAfter) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(problem.getStatus());
        if (retryAfter != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(Math.max(1, retryAfter.toSeconds())));
        }
        return builder.body(problem);
    }
}
