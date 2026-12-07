package io.github.abdallahalhiary.wardadmissions.staff.domain;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import org.junit.jupiter.api.Test;

class StaffMemberTest {

    @Test
    void usernamesAreLowerCasedAndValidated() {
        assertThat(StaffMember.create("R.Haddad", "Dr Rana Haddad", Role.DOCTOR).username())
                .isEqualTo("r.haddad");
        invalid("username", () -> StaffMember.create("1abc", "x", Role.NURSE));
        invalid("username", () -> StaffMember.create("ab", "x", Role.NURSE));
        invalid("username", () -> StaffMember.create("rana haddad", "x", Role.NURSE));
    }

    @Test
    void wardAssignments() {
        WardId ward = WardId.random();
        StaffMember nurse =
                StaffMember.create("l.saleh", "Layla Saleh", Role.NURSE).assignTo(ward);
        assertThat(nurse.worksOn(ward)).isTrue();
        assertThat(nurse.deactivate().worksOn(ward)).isFalse();
        assertThat(nurse.unassignFrom(ward).worksOn(ward)).isFalse();
        rule(
                BusinessRule.WARD_ASSIGNMENT_ROLE,
                () -> StaffMember.create("admin", "A", Role.ADMIN).assignTo(ward));
        rule(BusinessRule.STAFF_INACTIVE, () -> nurse.deactivate().assignTo(WardId.random()));
    }
}
