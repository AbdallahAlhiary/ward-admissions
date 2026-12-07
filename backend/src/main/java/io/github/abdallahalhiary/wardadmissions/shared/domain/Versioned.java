package io.github.abdallahalhiary.wardadmissions.shared.domain;

/**
 * Optimistic concurrency. Every mutable aggregate carries a version that starts at 0 and increases by one with each
 * stored change. A command names the version it was based on; the repository refuses the write if the stored version
 * moved on in the meantime.
 */
public interface Versioned {
    long version();

    static void requireVersion(String entity, Object id, long expected, long actual) {
        if (expected != actual) {
            throw ConflictException.staleVersion(entity, id, expected, actual);
        }
    }
}
