package io.github.abdallahalhiary.wardadmissions.platform.web;

import io.github.abdallahalhiary.wardadmissions.platform.persistence.PostgresErrors;
import io.github.abdallahalhiary.wardadmissions.shared.application.StorageUnavailableException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The outermost filter. Gives each request an id (logged with every line, returned in {@code X-Request-Id}), writes
 * one access-log line per request, and turns anything that escapes the filters below (for example the database being
 * unreachable while the session is loaded) into a problem response instead of the container's error page.
 *
 * <p>The access log has the method, the path without its query string (search terms can be patient names), the
 * status and the time taken. It never has headers, cookies or bodies.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    public static final String STAFF_ATTRIBUTE = RequestLoggingFilter.class.getName() + ".staff";

    private static final Logger access = LoggerFactory.getLogger("ward-admissions.access");
    private static final Logger log = LoggerFactory.getLogger(RequestLoggingFilter.class);

    private final Problems problems;

    public RequestLoggingFilter(Problems problems) {
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        String id = RequestCorrelation.start(request);
        response.setHeader(RequestCorrelation.HEADER, id);
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            handle(request, response, e);
        } finally {
            long millis = (System.nanoTime() - start) / 1_000_000;
            Object staff = request.getAttribute(STAFF_ATTRIBUTE);
            if (!request.getRequestURI().startsWith("/actuator/health")) {
                access.info(
                        "{} {} {} {}ms{}",
                        request.getMethod(),
                        request.getRequestURI(),
                        response.getStatus(),
                        millis,
                        staff == null ? "" : " staff=" + staff);
            }
            MDC.remove(RequestCorrelation.MDC_KEY);
        }
    }

    private void handle(HttpServletRequest request, HttpServletResponse response, Exception e) throws IOException {
        Throwable cause = e instanceof ServletException && e.getCause() != null ? e.getCause() : e;
        if (cause instanceof RuntimeException runtime && isStorageFailure(runtime)) {
            log.warn("database unavailable: {}", cause.toString());
            problems.write(
                    request,
                    response,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "STORAGE_UNAVAILABLE",
                    "The service cannot reach its database. Nothing was changed; try again shortly.",
                    Duration.ofSeconds(5));
            return;
        }
        log.error("unhandled error", cause);
        problems.write(
                request,
                response,
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Something went wrong on the server. Quote the request id if you report it.",
                null);
    }

    private static boolean isStorageFailure(RuntimeException e) {
        if (e instanceof StorageUnavailableException) {
            return true;
        }
        try {
            return PostgresErrors.translate(e) instanceof StorageUnavailableException;
        } catch (RuntimeException notTranslatable) {
            return false;
        }
    }
}
