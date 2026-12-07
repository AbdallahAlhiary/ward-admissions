package io.github.abdallahalhiary.wardadmissions.patient.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import java.time.LocalDate;
import java.util.regex.Pattern;

/** Validated demographic details. Construct through {@link #of}, which reports every problem at once. */
public record PatientDetails(String givenName, String familyName, LocalDate dateOfBirth, Sex sex, String phone) {

    /** International format with optional spaces or dashes: "+962 7 9123 4567". */
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9][0-9 -]{6,18}[0-9]");

    static final int OLDEST_AGE_YEARS = 130;

    public static PatientDetails of(
            String givenName, String familyName, LocalDate dateOfBirth, Sex sex, String phone, LocalDate today) {
        Checks checks = Checks.start();
        String given = checks.text("givenName", givenName, 100);
        String family = checks.text("familyName", familyName, 100);
        checks.notNull(dateOfBirth, "dateOfBirth");
        if (dateOfBirth != null) {
            checks.require(!dateOfBirth.isAfter(today), "dateOfBirth", "must not be in the future");
            checks.require(
                    !dateOfBirth.isBefore(today.minusYears(OLDEST_AGE_YEARS)),
                    "dateOfBirth",
                    "must be within the last " + OLDEST_AGE_YEARS + " years");
        }
        checks.notNull(sex, "sex");
        String cleanPhone = null;
        if (phone != null && !phone.isBlank()) {
            cleanPhone = phone.strip();
            checks.require(
                    PHONE.matcher(cleanPhone).matches(), "phone", "must be a phone number such as +962 7 9123 4567");
        }
        checks.throwIfInvalid();
        return new PatientDetails(given, family, dateOfBirth, sex, cleanPhone);
    }

    public NameKey nameKey() {
        return NameKey.of(givenName, familyName);
    }
}
