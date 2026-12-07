package io.github.abdallahalhiary.wardadmissions.shared.application;

import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Wraps a state-changing action so that repeating it with the same key returns the first result instead of acting
 * again. Must be called inside the transaction that performs the action, so the claim, the change and the recorded
 * result commit or roll back together: a failed attempt leaves the key free for a retry.
 */
public final class Idempotency {

    private final IdempotencyStore store;

    public Idempotency(IdempotencyStore store) {
        this.store = store;
    }

    /**
     * @param command the request as received (a record); its value is fingerprinted, so the same key with different
     *     content is refused rather than silently answered with the old result
     */
    public UUID once(
            StaffId actor, IdempotencyKey key, String operation, Object command, Instant now, Supplier<UUID> action) {
        String fingerprint = fingerprint(operation, command);
        Optional<IdempotencyStore.Outcome> earlier = store.claim(actor, key, operation, fingerprint, now);
        if (earlier.isPresent()) {
            IdempotencyStore.Outcome outcome = earlier.get();
            if (!outcome.operation().equals(operation) || !outcome.fingerprint().equals(fingerprint)) {
                throw new ConflictException(
                        ConflictException.Reason.IDEMPOTENCY_KEY_REUSED,
                        "this request key was already used for a different request");
            }
            return outcome.resultId();
        }
        UUID result = action.get();
        store.complete(actor, key, result);
        return result;
    }

    static String fingerprint(String operation, Object command) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((operation + "\n" + command).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
