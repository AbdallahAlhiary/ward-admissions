package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.shared.domain.DomainException;

/**
 * Sign-in failed. The same message whatever the cause (unknown username, wrong password, deactivated account), so the
 * response does not tell anyone which usernames exist. The cause is in the audit trail.
 */
@SuppressWarnings("serial")
public final class AuthenticationFailedException extends DomainException {

    public AuthenticationFailedException() {
        super("AUTHENTICATION_FAILED", "the username or password is incorrect");
    }
}
