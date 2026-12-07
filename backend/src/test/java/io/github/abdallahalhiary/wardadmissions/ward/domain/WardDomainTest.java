package io.github.abdallahalhiary.wardadmissions.ward.domain;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import org.junit.jupiter.api.Test;

class WardDomainTest {

    @Test
    void wardCodesAreNormalisedAndValidated() {
        assertThat(Ward.create(" icu-2 ", "Intensive Care").code()).isEqualTo("ICU-2");
        invalid("code", () -> Ward.create("2ICU", "x"));
        invalid("code", () -> Ward.create("I", "x"));
        invalid("name", () -> Ward.create("ICU", ""));
    }

    @Test
    void bedsGoOutOfServiceWithAReasonAndBack() {
        Bed bed = Bed.create(Room.create(WardId.random(), "Room 1"), "M-1");
        invalid("reason", () -> bed.takeOutOfService(" "));
        Bed out = bed.takeOutOfService("Deep clean");
        assertThat(out.inService()).isFalse();
        assertThat(out.outOfServiceReason()).isEqualTo("Deep clean");
        rule(BusinessRule.BED_ALREADY_OUT_OF_SERVICE, () -> out.takeOutOfService("again"));
        Bed back = out.returnToService();
        assertThat(back.inService()).isTrue();
        assertThat(back.outOfServiceReason()).isNull();
        rule(BusinessRule.BED_ALREADY_IN_SERVICE, back::returnToService);
    }
}
