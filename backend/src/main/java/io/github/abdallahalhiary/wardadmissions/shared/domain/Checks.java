package io.github.abdallahalhiary.wardadmissions.shared.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Collects field problems so a caller sees all of them at once. Text is normalised as it is checked: {@link #text}
 * trims and collapses internal whitespace, and returns the cleaned value for the caller to store.
 */
public final class Checks {

    private final List<ValidationException.Violation> violations = new ArrayList<>();

    public static Checks start() {
        return new Checks();
    }

    public Checks require(boolean condition, String field, String message) {
        if (!condition) {
            violations.add(new ValidationException.Violation(field, message));
        }
        return this;
    }

    public Checks notNull(Object value, String field) {
        return require(value != null, field, "is required");
    }

    /** Required text, cleaned. Returns {@code null} (and records a violation) when missing or too long. */
    public String text(String field, String value, int maxLength) {
        String cleaned = clean(value);
        if (cleaned == null || cleaned.isEmpty()) {
            require(false, field, "is required");
            return null;
        }
        if (cleaned.length() > maxLength) {
            require(false, field, "must be at most " + maxLength + " characters");
            return null;
        }
        if (cleaned.chars().anyMatch(Character::isISOControl)) {
            require(false, field, "must not contain control characters");
            return null;
        }
        return cleaned;
    }

    /** Optional text, cleaned; blank becomes {@code null}. Line breaks are kept for notes. */
    public String optionalText(String field, String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String cleaned = value.strip();
        if (cleaned.length() > maxLength) {
            require(false, field, "must be at most " + maxLength + " characters");
            return null;
        }
        if (cleaned.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) {
            require(false, field, "must not contain control characters");
            return null;
        }
        return cleaned;
    }

    public String matches(String field, String value, Pattern pattern, String description) {
        String cleaned = text(field, value, 64);
        if (cleaned != null && !pattern.matcher(cleaned).matches()) {
            require(false, field, "must be " + description);
            return null;
        }
        return cleaned;
    }

    public boolean ok() {
        return violations.isEmpty();
    }

    public void throwIfInvalid() {
        if (!violations.isEmpty()) {
            throw new ValidationException(violations);
        }
    }

    private static String clean(String value) {
        return value == null ? null : value.strip().replaceAll("\\s+", " ");
    }
}
