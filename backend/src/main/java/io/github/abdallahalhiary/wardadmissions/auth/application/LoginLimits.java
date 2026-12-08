package io.github.abdallahalhiary.wardadmissions.auth.application;

import java.time.Duration;

/**
 * Sign-in attempt limits per window. A username and address together get few attempts (one person mistyping); a
 * username from anywhere gets more (it locks the account against a spread-out guessing attack, at the cost that
 * someone can lock a known username for one window); one address gets the most (several staff behind one network
 * address).
 */
public record LoginLimits(Duration window, int perUserAndAddress, int perUser, int perAddress) {

    public static final LoginLimits DEFAULT = new LoginLimits(Duration.ofMinutes(15), 5, 20, 50);

    public LoginLimits {
        if (window.isNegative() || window.isZero() || perUserAndAddress < 1 || perUser < 1 || perAddress < 1) {
            throw new IllegalArgumentException("login limits must be positive");
        }
    }
}
