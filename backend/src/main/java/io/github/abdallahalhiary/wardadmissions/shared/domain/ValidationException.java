package io.github.abdallahalhiary.wardadmissions.shared.domain;

import java.util.List;
import java.util.stream.Collectors;

/** Input that is malformed on its own, before any business rule is checked. Lists every problem, not just the first. */
@SuppressWarnings("serial")
public final class ValidationException extends DomainException {

    private final List<Violation> violations;

    public ValidationException(List<Violation> violations) {
        super(
                "VALIDATION_FAILED",
                violations.stream().map(v -> v.field() + ": " + v.message()).collect(Collectors.joining("; ")));
        if (violations.isEmpty()) {
            throw new IllegalArgumentException("a validation failure needs at least one violation");
        }
        this.violations = List.copyOf(violations);
    }

    public static ValidationException of(String field, String message) {
        return new ValidationException(List.of(new Violation(field, message)));
    }

    public List<Violation> violations() {
        return violations;
    }

    public record Violation(String field, String message) {}
}
