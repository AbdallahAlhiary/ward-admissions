package io.github.abdallahalhiary.wardadmissions.shared.domain;

/**
 * The request was based on state that has since changed, or repeats an earlier request in an inconsistent way. The
 * client should reload and decide again; retrying the same request unchanged will fail the same way.
 */
@SuppressWarnings("serial")
public final class ConflictException extends DomainException {

    public enum Reason {
        /** The record was changed by someone else after the client read it. */
        STALE_VERSION,
        /** The idempotency key was already used for a different request. */
        IDEMPOTENCY_KEY_REUSED,
        /**
         * Another request held the record for too long (lock timeout) or the database broke a deadlock. Nothing was
         * stored; retrying the same request is safe.
         */
        BUSY
    }

    private final Reason reason;

    public ConflictException(Reason reason, String message) {
        super(reason.name(), message);
        this.reason = reason;
    }

    public static ConflictException staleVersion(String entity, Object id, long expected, long actual) {
        return new ConflictException(
                Reason.STALE_VERSION,
                entity + " " + id + " was changed by someone else (expected version " + expected + ", now " + actual
                        + ")");
    }

    public Reason reason() {
        return reason;
    }
}
