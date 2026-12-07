package io.github.abdallahalhiary.wardadmissions.ward.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import java.util.Objects;
import java.util.regex.Pattern;

/** A ward (Smart Care's "section"): the unit nurses are assigned to and the scope of the bed board. */
public record Ward(WardId id, String code, String name, boolean active) {

    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9-]{1,11}");

    public Ward {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(name, "name");
    }

    public static Ward create(String code, String name) {
        Checks checks = Checks.start();
        String cleanCode = checks.matches(
                "code",
                code == null ? null : code.toUpperCase(java.util.Locale.ROOT),
                CODE,
                "2-12 characters: capital letters, digits or '-', starting with a letter");
        String cleanName = checks.text("name", name, 100);
        checks.throwIfInvalid();
        return new Ward(WardId.random(), cleanCode, cleanName, true);
    }
}
