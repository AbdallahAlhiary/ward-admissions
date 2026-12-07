package io.github.abdallahalhiary.wardadmissions.shared.application;

/**
 * The database could not be reached (connection refused or lost, server restarting, pool exhausted). Nothing was
 * stored; the same request can be retried with the same idempotency key. Reported to clients as 503.
 */
@SuppressWarnings("serial")
public final class StorageUnavailableException extends RuntimeException {

    public StorageUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }

    public String code() {
        return "STORAGE_UNAVAILABLE";
    }
}
