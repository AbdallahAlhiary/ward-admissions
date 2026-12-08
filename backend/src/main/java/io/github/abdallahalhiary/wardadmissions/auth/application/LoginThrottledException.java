package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.shared.domain.DomainException;
import java.time.Duration;

/** Too many sign-in attempts for this username or from this address; the password was not checked. */
@SuppressWarnings("serial")
public final class LoginThrottledException extends DomainException {

    private final Duration retryAfter;

    public LoginThrottledException(Duration retryAfter) {
        super("LOGIN_THROTTLED", "too many sign-in attempts; try again later");
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
