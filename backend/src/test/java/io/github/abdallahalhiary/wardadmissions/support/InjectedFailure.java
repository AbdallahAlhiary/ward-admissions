package io.github.abdallahalhiary.wardadmissions.support;

/** Thrown by {@link Faults} in place of a database error, part-way through a real PostgreSQL transaction. */
@SuppressWarnings("serial")
public final class InjectedFailure extends RuntimeException {

    InjectedFailure(String operation) {
        super("injected failure at " + operation);
    }
}
