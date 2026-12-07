package io.github.abdallahalhiary.wardadmissions.shared.application;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Remembers the outcome of each keyed request. Keys are scoped to the staff member, so one user can never replay or
 * block another user's request.
 */
public interface IdempotencyStore {

    /**
     * Claims the key inside the current transaction. Returns empty if this request is the first to use it; the caller
     * then performs the action and calls {@link #complete}. Returns the earlier outcome if the key was already used.
     * A concurrent first attempt with the same key makes this call wait until that transaction ends (in PostgreSQL the
     * claim is an INSERT on the primary key).
     */
    Optional<Outcome> claim(StaffId actor, IdempotencyKey key, String operation, String fingerprint, Instant at);

    void complete(StaffId actor, IdempotencyKey key, UUID resultId);

    record Outcome(String operation, String fingerprint, UUID resultId) {}
}
