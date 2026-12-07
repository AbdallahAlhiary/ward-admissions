package io.github.abdallahalhiary.wardadmissions.procedure.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/** Catalogue code such as {@code BLOOD-CBC} or {@code XRAY-CHEST}. */
public record ProcedureCode(String value) {

    private static final Pattern FORMAT = Pattern.compile("[A-Z][A-Z0-9-]{1,23}");

    public ProcedureCode {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches()) {
            throw ValidationException.of(
                    "code", "must be 2-24 characters: capital letters, digits or '-', starting with a letter");
        }
    }

    public static ProcedureCode parse(String text) {
        if (text == null || text.isBlank()) {
            throw ValidationException.of("code", "is required");
        }
        return new ProcedureCode(text.strip().toUpperCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return value;
    }
}
