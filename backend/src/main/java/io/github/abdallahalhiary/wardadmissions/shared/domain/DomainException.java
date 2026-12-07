package io.github.abdallahalhiary.wardadmissions.shared.domain;

/**
 * Base type for every failure the core reports on purpose. Each subtype maps to one kind of HTTP problem later
 * (validation 400/422, not found 404, rule 409/422, conflict 409, access 403), and {@link #code()} is the stable,
 * machine-readable identifier clients can switch on.
 */
@SuppressWarnings("serial")
public abstract class DomainException extends RuntimeException {

    private final String code;

    protected DomainException(String code, String message) {
        super(message, null, false, false);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
