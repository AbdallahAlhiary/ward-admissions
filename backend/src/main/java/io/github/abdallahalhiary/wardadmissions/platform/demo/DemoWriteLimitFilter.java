package io.github.abdallahalhiary.wardadmissions.platform.demo;

import io.github.abdallahalhiary.wardadmissions.platform.security.ProxyGateFilter;
import io.github.abdallahalhiary.wardadmissions.platform.web.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Demo deployments only: caps how many state-changing requests one client address can make per minute, so a script
 * cannot fill the free database or keep the service busy for everyone else. Reads are not limited, and neither is
 * signing out, which must always work. The count is kept in memory, which is enough for the single instance a demo
 * runs as; the address is the one the proxy vouched for.
 */
public final class DemoWriteLimitFilter extends OncePerRequestFilter {

    private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");
    private static final String SIGN_OUT = "/api/v1/auth/logout";
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int MAX_TRACKED = 10_000;

    private record Window(Instant start, int count) {}

    private final int limit;
    private final Clock clock;
    private final Problems problems;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public DemoWriteLimitFilter(int limit, Clock clock, Problems problems) {
        this.limit = limit;
        this.clock = clock;
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !WRITES.contains(request.getMethod()) || !path.startsWith("/api/") || path.equals(SIGN_OUT);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Instant now = clock.instant();
        if (windows.size() > MAX_TRACKED) {
            windows.values().removeIf(w -> w.start().plus(WINDOW).isBefore(now));
        }
        Window window = windows.compute(ProxyGateFilter.clientAddress(request), (address, current) -> {
            if (current == null || !current.start().plus(WINDOW).isAfter(now)) {
                return new Window(now, 1);
            }
            return new Window(current.start(), current.count() + 1);
        });
        if (window.count() > limit) {
            problems.write(
                    request,
                    response,
                    HttpStatus.TOO_MANY_REQUESTS,
                    "DEMO_RATE_LIMITED",
                    "too many changes from this address; the demo allows " + limit + " a minute",
                    Duration.between(now, window.start().plus(WINDOW)));
            return;
        }
        chain.doFilter(request, response);
    }
}
