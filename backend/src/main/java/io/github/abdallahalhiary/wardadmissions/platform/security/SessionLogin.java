package io.github.abdallahalhiary.wardadmissions.platform.security;

import io.github.abdallahalhiary.wardadmissions.auth.application.SignedIn;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;

/**
 * Puts a signed-in staff member into the HTTP session. Every time the identity in a session changes (sign-in, the
 * end of a temporary password) the session id is replaced and a new CSRF token issued, so an id or token seen before
 * the change is worthless after it.
 */
public final class SessionLogin {

    private final SessionAuthenticationStrategy rotation;
    private final SecurityContextRepository contexts;

    SessionLogin(SessionAuthenticationStrategy rotation, SecurityContextRepository contexts) {
        this.rotation = rotation;
        this.contexts = contexts;
    }

    public StaffPrincipal signIn(SignedIn who, HttpServletRequest request, HttpServletResponse response) {
        StaffPrincipal principal = new StaffPrincipal(
                who.staffId().value(), who.username(), who.role().name(), who.mustChangePassword());
        establish(principal, request, response);
        return principal;
    }

    public void passwordChanged(StaffPrincipal before, HttpServletRequest request, HttpServletResponse response) {
        establish(before.withPasswordChanged(), request, response);
    }

    private void establish(StaffPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + principal.role())));
        request.getSession(); // a session must exist for its id to be changed
        rotation.onAuthentication(authentication, request, response);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        CsrfToken fresh = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (fresh != null) {
            fresh.getToken(); // loading the deferred token writes the new XSRF-TOKEN cookie
        }
    }
}
