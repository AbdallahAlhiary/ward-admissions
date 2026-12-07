package io.github.abdallahalhiary.wardadmissions.shared.application;

import java.util.function.Supplier;

/**
 * Runs work as one database transaction: all of it is stored, or none of it is. Any exception rolls the work back and
 * is rethrown unchanged.
 *
 * <p>Isolation is READ COMMITTED plus the explicit locks the repositories take ({@code lock...} methods). Services take
 * locks in one fixed order to rule out deadlocks: patient, admission, staff member, bed.
 */
public interface TransactionRunner {

    <T> T inTransaction(Supplier<T> work);

    default void run(Runnable work) {
        inTransaction(() -> {
            work.run();
            return null;
        });
    }
}
