package io.github.abdallahalhiary.wardadmissions.platform.security;

import io.github.abdallahalhiary.wardadmissions.auth.application.AuthenticationService;
import io.github.abdallahalhiary.wardadmissions.platform.web.Problems;
import io.github.abdallahalhiary.wardadmissions.platform.web.RequestLoggingFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Session rules that Spring Security does not have: a maximum lifetime however active the session is, and the
 * change-password step for someone signed in with a temporary password. Runs inside the security chain, after the
 * session's security context is loaded.
 */
final class SessionPolicyFilter extends OncePerRequestFilter {

    /** What someone with a temporary password may still do. */
    private static final Set<String> ALLOWED_BEFORE_PASSWORD_CHANGE = Set.of(
            "/api/v1/auth/session",
            "/api/v1/auth/me",
            "/api/v1/auth/password",
            "/api/v1/auth/logout",
            "/api/v1/auth/csrf");

    private final Duration absoluteLifetime;
    private final AuthenticationService authentication;
    private final Problems problems;
    private final Clock clock = Clock.systemUTC(); // the same clock Spring Session stamps sessions with

    SessionPolicyFilter(Duration absoluteLifetime, AuthenticationService authentication, Problems problems) {
        this.absoluteLifetime = absoluteLifetime;
        this.authentication = authentication;
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof StaffPrincipal principal) {
            request.setAttribute(RequestLoggingFilter.STAFF_ATTRIBUTE, principal.staffId());
            HttpSession session = request.getSession(false);
            if (session != null
                    && Instant.ofEpochMilli(session.getCreationTime())
                            .plus(absoluteLifetime)
                            .isBefore(clock.instant())) {
                session.invalidate();
                SecurityContextHolder.clearContext();
                authentication.recordSessionExpired(principal.id());
                problems.write(
                        request,
                        response,
                        HttpStatus.UNAUTHORIZED,
                        "SESSION_EXPIRED",
                        "Your session has ended. Sign in again.",
                        null);
                return;
            }
            if (principal.passwordChangeRequired()
                    && !ALLOWED_BEFORE_PASSWORD_CHANGE.contains(request.getRequestURI())) {
                problems.write(
                        request,
                        response,
                        HttpStatus.FORBIDDEN,
                        "PASSWORD_CHANGE_REQUIRED",
                        "Choose a new password before continuing.",
                        null);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
