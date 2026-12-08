package io.github.abdallahalhiary.wardadmissions.auth.domain;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordPolicyTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "correct horse battery", // spaces and words are fine
                "twelve chars", // exactly the minimum
                "ابدأ المناوبة الليلية الآن", // 26 characters, 48 bytes
            })
    void longPassphrasesAreAccepted(String password) {
        assertThatCode(() -> PasswordPolicy.check("password", password, "l.saleh"))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "eleven char", // too short
                "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaab", // 66: too long
                "aaaabbbbaaaabbbb", // only 2 different characters
                "tab\there is not ok", // control character
                "my name is L.Saleh!", // contains the username, whatever the case
                "حرف حرف حرف حرف حرف حرف حرف حرف حرف حرف حرف", // 43 characters but 76 bytes: bcrypt would cut it
            })
    void weakOrUnsafePasswordsAreRefused(String password) {
        invalid("password", () -> PasswordPolicy.check("password", password, "l.saleh"));
    }
}
