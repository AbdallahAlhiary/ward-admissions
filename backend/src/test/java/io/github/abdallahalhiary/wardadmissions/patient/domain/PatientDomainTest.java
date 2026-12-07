package io.github.abdallahalhiary.wardadmissions.patient.domain;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import java.time.LocalDate;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PatientDomainTest {

    static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    @Nested
    class HospitalNumbers {

        @Test
        void areFormattedWithACheckDigit() {
            assertThat(HospitalNumber.fromSequence(1).value()).isEqualTo("WA-0000001-8");
            assertThat(HospitalNumber.fromSequence(123).value()).matches("WA-0000123-\\d");
        }

        @Test
        void parsingIsCaseAndSpaceTolerant() {
            String number = HospitalNumber.fromSequence(4711).value();
            assertThat(HospitalNumber.parse("  " + number.toLowerCase() + " ").value())
                    .isEqualTo(number);
        }

        @Test
        void everySingleDigitTypoIsRejected() {
            for (long seq = 1; seq < 2_000; seq += 37) {
                String valid = HospitalNumber.fromSequence(seq).value();
                for (int pos = 3; pos < valid.length(); pos++) {
                    if (!Character.isDigit(valid.charAt(pos))) continue;
                    for (char d = '0'; d <= '9'; d++) {
                        if (d == valid.charAt(pos)) continue;
                        String typo = valid.substring(0, pos) + d + valid.substring(pos + 1);
                        assertThatThrownBy(() -> new HospitalNumber(typo)).isInstanceOf(ValidationException.class);
                    }
                }
            }
        }

        @Test
        void swappingTwoNeighbouringDigitsIsRejected() {
            for (long seq = 1; seq < 5_000; seq += 13) {
                String digits = "%07d".formatted(seq);
                String valid = HospitalNumber.fromSequence(seq).value();
                for (int i = 0; i < 6; i++) {
                    char a = digits.charAt(i), b = digits.charAt(i + 1);
                    // Luhn cannot see 09 <-> 90; every other adjacent swap of different digits is caught.
                    if (a == b || (a == '0' && b == '9') || (a == '9' && b == '0')) continue;
                    String swapped = digits.substring(0, i) + b + a + digits.substring(i + 2);
                    String typo = "WA-" + swapped + valid.substring(10);
                    assertThatThrownBy(() -> new HospitalNumber(typo)).isInstanceOf(ValidationException.class);
                }
            }
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "WA-123-4", "XX-0000001-8", "WA-0000001-9", "WA-00000O1-8"})
        void malformedNumbersAreRejected(String text) {
            assertThatThrownBy(() -> HospitalNumber.parse(text)).isInstanceOf(ValidationException.class);
        }
    }

    @Nested
    class Details {

        @Test
        void cleansWhitespace() {
            PatientDetails d = PatientDetails.of(
                    "  Lina ", " Al   Haddad ", LocalDate.of(1990, 1, 1), Sex.FEMALE, " +962 7 9123 4567 ", TODAY);
            assertThat(d.givenName()).isEqualTo("Lina");
            assertThat(d.familyName()).isEqualTo("Al Haddad");
            assertThat(d.phone()).isEqualTo("+962 7 9123 4567");
        }

        @Test
        void reportsEveryProblemAtOnce() {
            assertThatThrownBy(() -> PatientDetails.of(" ", null, TODAY.plusDays(1), null, "call me", TODAY))
                    .isInstanceOfSatisfying(
                            ValidationException.class,
                            e -> assertThat(e.violations())
                                    .extracting(ValidationException.Violation::field)
                                    .containsExactlyInAnyOrder(
                                            "givenName", "familyName", "dateOfBirth", "sex", "phone"));
        }

        @Test
        void birthDateBounds() {
            invalid("dateOfBirth", () -> PatientDetails.of("A", "B", TODAY.plusDays(1), Sex.MALE, null, TODAY));
            invalid("dateOfBirth", () -> PatientDetails.of("A", "B", TODAY.minusYears(131), Sex.MALE, null, TODAY));
            assertThat(PatientDetails.of("A", "B", TODAY, Sex.MALE, null, TODAY).dateOfBirth())
                    .isEqualTo(TODAY);
        }

        @Test
        void rejectsControlCharactersAndOverlongNames() {
            invalid("givenName", () -> PatientDetails.of("Li\u0000na", "B", TODAY, Sex.MALE, null, TODAY));
            invalid("familyName", () -> PatientDetails.of("A", "x".repeat(101), TODAY, Sex.MALE, null, TODAY));
        }
    }

    @Test
    void nameKeysIgnoreCaseAccentsAndPunctuation() {
        NameKey key = NameKey.of("Lina", "Haddad");
        assertThat(NameKey.of("LINA", "  haddad")).isEqualTo(key);
        assertThat(NameKey.of("Líña", "Hàddad")).isEqualTo(key);
        assertThat(NameKey.of("Lina", "Haddad.")).isEqualTo(key);
        assertThat(NameKey.of("Lina", "Hadad")).isNotEqualTo(key);
    }
}
