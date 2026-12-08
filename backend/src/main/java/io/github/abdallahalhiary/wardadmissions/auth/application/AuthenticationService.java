package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.auth.domain.PasswordPolicy;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.AccessDeniedException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Staff sign-in, sign-out and password changes.
 *
 * <p>Sign-in runs in three steps so that no database connection is held while the password hash is computed (bcrypt
 * takes tens of milliseconds, far longer on a throttled free-tier CPU):
 *
 * <ol>
 *   <li>One transaction counts the attempt against three keys (username, address, both) and reads the account. If any
 *       count is over its limit, the attempt is refused without looking at the password.
 *   <li>The password is checked outside any transaction. For an unknown username a dummy hash is checked instead, so
 *       the response time does not reveal whether the account exists.
 *   <li>A second transaction records the outcome: on success the counts for this username are cleared.
 * </ol>
 *
 * The client sees the same {@link AuthenticationFailedException} for every kind of failure; the audit trail records
 * which one it was. The password and the typed username are never logged or audited.
 */
public final class AuthenticationService {

    private final UseCaseSupport support;
    private final CredentialStore credentials;
    private final PasswordHasher hasher;
    private final LoginThrottle throttle;
    private final SessionTerminator sessions;
    private final LoginLimits limits;
    private final WardRepository wards;

    public AuthenticationService(
            UseCaseSupport support,
            CredentialStore credentials,
            PasswordHasher hasher,
            LoginThrottle throttle,
            SessionTerminator sessions,
            LoginLimits limits,
            WardRepository wards) {
        this.support = support;
        this.credentials = credentials;
        this.hasher = hasher;
        this.throttle = throttle;
        this.sessions = sessions;
        this.limits = limits;
        this.wards = wards;
    }

    /** Reloaded on every call, so a deactivated account or a changed ward assignment shows at once. */
    public CurrentUser currentUser(StaffId staffId) {
        return support.execute(staffId, actor -> {
            Optional<Credential> credential = credentials.findByStaff(actor.id());
            List<Ward> assigned = actor.wards().stream()
                    .map(wards::findWard)
                    .flatMap(Optional::stream)
                    .sorted(Comparator.comparing(Ward::code))
                    .toList();
            return new CurrentUser(
                    actor,
                    assigned,
                    credential.map(Credential::mustChange).orElse(false),
                    credential.map(Credential::systemManaged).orElse(false));
        });
    }

    public SignedIn login(LoginAttempt attempt) {
        String typed =
                attempt.username() == null ? "" : attempt.username().strip().toLowerCase(Locale.ROOT);
        String username = typed.length() > 64 ? typed.substring(0, 64) : typed;
        String password = attempt.password() == null ? "" : attempt.password();
        String address = attempt.clientAddress() == null ? "unknown" : attempt.clientAddress();
        ThrottleKeys keys = ThrottleKeys.of(username, address);

        Step1 first = support.inTransaction(() -> {
            Instant now = support.now();
            Optional<Duration> wait = countAttempt(keys, now);
            if (wait.isPresent()) {
                support.audit(
                        StaffId.ANONYMOUS,
                        AuditAction.LOGIN_THROTTLED,
                        "login",
                        "-",
                        null,
                        Map.of("clientAddress", shorten(address)));
                return new Step1(Optional.empty(), wait);
            }
            return new Step1(credentials.findByUsername(username), Optional.empty());
        });
        if (first.throttledFor().isPresent()) {
            throw new LoginThrottledException(first.throttledFor().get());
        }

        Optional<Credential> account = first.account();
        String hash = account.map(Credential::passwordHash).orElse(null);
        boolean passwordMatches = hasher.matches(password, hash == null ? hasher.unusableHash() : hash) && hash != null;
        String failure = account.isEmpty()
                ? "UNKNOWN_USERNAME"
                : hash == null ? "NO_PASSWORD_SET" : !passwordMatches ? "WRONG_PASSWORD" : null;
        if (failure == null && !account.get().active()) {
            failure = "ACCOUNT_INACTIVE";
        }

        String reason = failure;
        return support.inTransaction(() -> {
                    Map<String, String> details = new LinkedHashMap<>();
                    details.put("clientAddress", shorten(address));
                    if (reason != null) {
                        details.put("reason", reason);
                        support.audit(
                                StaffId.ANONYMOUS,
                                AuditAction.LOGIN_FAILED,
                                account.isPresent() ? "staff" : "login",
                                account.map(c -> c.staffId().toString()).orElse("-"),
                                null,
                                details);
                        return Optional.<SignedIn>empty();
                    }
                    Credential c = account.get();
                    throttle.clear(keys.userAndAddress());
                    throttle.clear(keys.user());
                    throttle.forgive(keys.address());
                    support.audit(c.staffId(), AuditAction.LOGIN_SUCCEEDED, "staff", c.staffId(), null, details);
                    return Optional.of(
                            new SignedIn(c.staffId(), c.username(), c.displayName(), c.role(), c.mustChange()));
                })
                .orElseThrow(AuthenticationFailedException::new);
    }

    public void recordLogout(StaffId staffId) {
        support.inTransaction(() -> {
            support.audit(staffId, AuditAction.LOGOUT, "staff", staffId, null, Map.of());
            return null;
        });
    }

    /** Records that the server ended a session because it reached its maximum lifetime. */
    public void recordSessionExpired(StaffId staffId) {
        support.inTransaction(() -> {
            support.audit(staffId, AuditAction.SESSION_EXPIRED, "staff", staffId, null, Map.of());
            return null;
        });
    }

    /**
     * Changes the caller's own password after checking the current one. Every other session of this staff member ends,
     * so a stolen session cannot outlive a password change.
     */
    public void changePassword(StaffId actorId, String currentPassword, String newPassword, String currentSessionId) {
        Credential before = support.execute(
                actorId,
                actor -> credentials
                        .findByStaff(actor.id())
                        .orElseThrow(() -> AccessDeniedException.forAction("change password")));
        if (before.systemManaged()) {
            throw new BusinessRuleException(
                    BusinessRule.ACCOUNT_MANAGED_BY_ENVIRONMENT,
                    "this demonstration account's password cannot be changed");
        }
        if (currentPassword == null
                || before.passwordHash() == null
                || !hasher.matches(currentPassword, before.passwordHash())) {
            throw ValidationException.of("currentPassword", "is not your current password");
        }
        PasswordPolicy.check("newPassword", newPassword, before.username());
        if (newPassword.equals(currentPassword)) {
            throw ValidationException.of("newPassword", "must differ from the current password");
        }
        String newHash = hasher.hash(newPassword);
        support.execute(actorId, actor -> {
            Credential current = credentials.findByStaff(actor.id()).orElseThrow();
            if (!java.util.Objects.equals(current.passwordHash(), before.passwordHash())) {
                // Changed by someone else (an administrator reset) while we were hashing.
                throw ValidationException.of("currentPassword", "is not your current password");
            }
            credentials.setPassword(actor.id(), newHash, support.now(), false);
            int ended = sessions.endOtherSessions(actor.id(), currentSessionId);
            support.audit(
                    actor,
                    AuditAction.PASSWORD_CHANGED,
                    "staff",
                    actor.id(),
                    null,
                    Map.of("otherSessionsEnded", String.valueOf(ended)));
            return null;
        });
    }

    public int purgeThrottleOlderThan(Instant cutoff) {
        return support.inTransaction(() -> throttle.purgeOlderThan(cutoff));
    }

    private Optional<Duration> countAttempt(ThrottleKeys keys, Instant now) {
        Duration window = limits.window();
        Optional<Duration> wait = Optional.empty();
        wait = over(throttle.recordAttempt(keys.userAndAddress(), now, window), limits.perUserAndAddress(), now, wait);
        wait = over(throttle.recordAttempt(keys.user(), now, window), limits.perUser(), now, wait);
        wait = over(throttle.recordAttempt(keys.address(), now, window), limits.perAddress(), now, wait);
        return wait;
    }

    private Optional<Duration> over(LoginThrottle.Window counted, int limit, Instant now, Optional<Duration> sofar) {
        if (counted.attempts() <= limit) {
            return sofar;
        }
        Duration left = Duration.between(now, counted.startedAt().plus(limits.window()));
        Duration wait = left.isNegative() ? Duration.ofSeconds(1) : left;
        return Optional.of(sofar.map(w -> w.compareTo(wait) > 0 ? w : wait).orElse(wait));
    }

    private static String shorten(String text) {
        String clean = text.replaceAll("[^0-9A-Za-z:.\\-]", "?");
        return clean.length() <= 64 ? clean : clean.substring(0, 64);
    }

    private record Step1(Optional<Credential> account, Optional<Duration> throttledFor) {}
}
