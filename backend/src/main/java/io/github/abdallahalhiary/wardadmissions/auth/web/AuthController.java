package io.github.abdallahalhiary.wardadmissions.auth.web;

import io.github.abdallahalhiary.wardadmissions.auth.application.AuthenticationService;
import io.github.abdallahalhiary.wardadmissions.auth.application.CurrentUser;
import io.github.abdallahalhiary.wardadmissions.auth.application.LoginAttempt;
import io.github.abdallahalhiary.wardadmissions.auth.application.SignedIn;
import io.github.abdallahalhiary.wardadmissions.platform.security.ProxyGateFilter;
import io.github.abdallahalhiary.wardadmissions.platform.security.SessionLogin;
import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-in, the current user and password change. Sign-out is {@code POST /api/v1/auth/logout}, handled by Spring
 * Security (204). The identity of a request always comes from the session, never from the request body.
 */
@RestController
@RequestMapping("/api/v1/auth")
class AuthController {

    private final AuthenticationService authentication;
    private final SessionLogin sessions;

    AuthController(AuthenticationService authentication, SessionLogin sessions) {
        this.authentication = authentication;
        this.sessions = sessions;
    }

    /** Issues the CSRF token cookie. The app calls this once before signing in. */
    @GetMapping("/csrf")
    ResponseEntity<Void> csrf(CsrfToken token) {
        token.getToken();
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/login")
    CurrentUserResponse login(
            @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        SignedIn who = authentication.login(
                new LoginAttempt(body.username(), body.password(), ProxyGateFilter.clientAddress(request)));
        sessions.signIn(who, request, response);
        return CurrentUserResponse.of(authentication.currentUser(who.staffId()));
    }

    /**
     * Whether this browser is signed in, without treating "no" as an error: the app asks on every page load, and a
     * visitor who has not signed in yet is the normal case, not a failed request.
     */
    @GetMapping("/session")
    SessionResponse session(@AuthenticationPrincipal @Nullable StaffPrincipal me) {
        return me == null
                ? new SessionResponse(false, null)
                : new SessionResponse(true, CurrentUserResponse.of(authentication.currentUser(me.id())));
    }

    @GetMapping("/me")
    CurrentUserResponse me(@AuthenticationPrincipal StaffPrincipal me) {
        return CurrentUserResponse.of(authentication.currentUser(me.id()));
    }

    /** Ends every other session of this user and gives this one a new id and CSRF token. */
    @PostMapping("/password")
    ResponseEntity<Void> changePassword(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestBody ChangePasswordRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        authentication.changePassword(
                me.id(),
                body.currentPassword(),
                body.newPassword(),
                request.getSession().getId());
        sessions.passwordChanged(me, request, response);
        return ResponseEntity.noContent().build();
    }

    record LoginRequest(String username, String password) {
        @Override
        public String toString() {
            return "LoginRequest[***]";
        }
    }

    record ChangePasswordRequest(String currentPassword, String newPassword) {
        @Override
        public String toString() {
            return "ChangePasswordRequest[***]";
        }
    }

    record SessionResponse(boolean signedIn, @Nullable CurrentUserResponse user) {}

    record WardRef(UUID id, String code, String name) {}

    record CurrentUserResponse(
            UUID id,
            String username,
            String displayName,
            String role,
            List<WardRef> wards,
            boolean mustChangePassword,
            boolean demoAccount) {

        static CurrentUserResponse of(CurrentUser user) {
            return new CurrentUserResponse(
                    user.staff().id().value(),
                    user.staff().username(),
                    user.staff().displayName(),
                    user.staff().role().name(),
                    user.wards().stream()
                            .map(w -> new WardRef(w.id().value(), w.code(), w.name()))
                            .toList(),
                    user.mustChangePassword(),
                    user.demoAccount());
        }
    }
}
