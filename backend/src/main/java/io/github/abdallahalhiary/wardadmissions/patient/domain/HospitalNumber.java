package io.github.abdallahalhiary.wardadmissions.patient.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The number staff read out, type and print on wristbands, e.g. {@code WA-0000123-4}. The last digit is a Luhn check
 * digit, so a single mistyped digit or two swapped neighbouring digits are rejected instead of finding the wrong
 * patient. Smart Care identified patients by a number the user typed in, with no checks.
 */
public record HospitalNumber(String value) {

    private static final Pattern FORMAT = Pattern.compile("WA-(\\d{7})-(\\d)");

    public HospitalNumber {
        Objects.requireNonNull(value, "value");
        var m = FORMAT.matcher(value);
        if (!m.matches() || luhnCheckDigit(m.group(1)) != m.group(2).charAt(0) - '0') {
            throw ValidationException.of("hospitalNumber", "is not a valid hospital number");
        }
    }

    public static HospitalNumber fromSequence(long sequence) {
        if (sequence < 1 || sequence > 9_999_999) {
            throw new IllegalArgumentException("sequence out of range: " + sequence);
        }
        String digits = "%07d".formatted(sequence);
        return new HospitalNumber("WA-" + digits + "-" + luhnCheckDigit(digits));
    }

    public static HospitalNumber parse(String text) {
        if (text == null) {
            throw ValidationException.of("hospitalNumber", "is required");
        }
        return new HospitalNumber(text.strip().toUpperCase(java.util.Locale.ROOT));
    }

    static int luhnCheckDigit(String digits) {
        int sum = 0;
        boolean dbl = true;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (dbl) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            dbl = !dbl;
        }
        return (10 - sum % 10) % 10;
    }

    @Override
    public String toString() {
        return value;
    }
}
