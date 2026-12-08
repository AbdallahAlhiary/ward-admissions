package io.github.abdallahalhiary.wardadmissions.auth.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * What a staff password must be. Length matters most, so the rule is a long minimum and no composition rules. The
 * upper bound exists because bcrypt only reads the first 72 bytes: a longer password would be silently truncated.
 * The password itself never appears in a violation message.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 64;
    static final int MAX_BYTES = 72;

    private PasswordPolicy() {}

    public static void check(String field, String password, String username) {
        Checks checks = Checks.start();
        if (password == null || password.isEmpty()) {
            checks.require(false, field, "is required");
        } else {
            int length = password.codePointCount(0, password.length());
            checks.require(
                    length >= MIN_LENGTH && length <= MAX_LENGTH,
                    field,
                    "must be " + MIN_LENGTH + " to " + MAX_LENGTH + " characters");
            checks.require(
                    password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES,
                    field,
                    "is too long in bytes (" + MAX_BYTES + " at most); use fewer non-Latin characters");
            checks.require(
                    password.chars().noneMatch(Character::isISOControl), field, "must not contain control characters");
            checks.require(
                    password.codePoints().distinct().count() >= 4, field, "must use at least 4 different characters");
            checks.require(
                    username == null || !password.toLowerCase(Locale.ROOT).contains(username.toLowerCase(Locale.ROOT)),
                    field,
                    "must not contain the username");
        }
        checks.throwIfInvalid();
    }
}
