package io.github.abdallahalhiary.wardadmissions.auth.application;

import java.time.Duration;
import java.time.Instant;

/** Counts sign-in attempts per key in fixed windows. Keys arrive already hashed. */
public interface LoginThrottle {

    /**
     * Counts one attempt and returns the count in the current window, including this one. Starts a new window if the
     * stored one is older than {@code window}. Concurrent attempts on the same key are counted one after the other.
     */
    Window recordAttempt(String key, Instant now, Duration window);

    /** Forgets the key (after a successful sign-in, or a password reset). */
    void clear(String key);

    /** Takes back one counted attempt, never below zero. */
    void forgive(String key);

    int purgeOlderThan(Instant cutoff);

    record Window(int attempts, Instant startedAt) {}
}
