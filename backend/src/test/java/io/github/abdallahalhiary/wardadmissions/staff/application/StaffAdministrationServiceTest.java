package io.github.abdallahalhiary.wardadmissions.staff.application;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.denied;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.auth.application.LoginAttempt;
import io.github.abdallahalhiary.wardadmissions.auth.application.SignedIn;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import org.junit.jupiter.api.Test;

class StaffAdministrationServiceTest {

    final Hospital h = new Hospital();

    @Test
    void theFirstAdministratorIsCreatedOnceWithATemporaryPassword() {
        assertThat(h.staffAdmin.bootstrapAdministrator("first.admin", "Temporary-Pass-77"))
                .as("an administrator already exists")
                .isEmpty();

        h.database.reset();
        StaffId first = h.staffAdmin
                .bootstrapAdministrator("first.admin", "Temporary-Pass-77")
                .orElseThrow();
        assertThat(h.staffAdmin.bootstrapAdministrator("second.admin", "Temporary-Pass-77"))
                .isEmpty();

        SignedIn signedIn = h.auth.login(new LoginAttempt("first.admin", "Temporary-Pass-77", "192.0.2.1"));
        assertThat(signedIn.staffId()).isEqualTo(first);
        assertThat(signedIn.role()).isEqualTo(Role.ADMIN);
        assertThat(signedIn.mustChangePassword()).isTrue();
    }

    @Test
    void administratorsChangeTheirOwnPasswordTheOrdinaryWay() {
        rule(BusinessRule.SELF_PASSWORD_RESET, () -> h.staffAdmin.resetPassword(h.admin, h.admin, "Temporary-Pass-77"));
    }

    @Test
    void usernamesAreUnique() {
        rule(BusinessRule.USERNAME_TAKEN, () -> h.staffAdmin.create(h.admin, "R.Haddad", "Someone", Role.NURSE));
    }

    @Test
    void aDoctorWithAdmittedPatientsMustHandThemOverBeforeDeactivation() {
        AdmissionId id = h.admitToMed(h.registerPatient("Lina", "Haddad"), 0);
        long version = h.staff(h.drHaddad).version();
        rule(BusinessRule.STAFF_HAS_ACTIVE_PATIENTS, () -> h.staffAdmin.deactivate(h.admin, h.drHaddad, version));
        h.admissions.changeAttendingDoctor(h.drHaddad, id, 0, h.drNasser);
        h.staffAdmin.deactivate(h.admin, h.drHaddad, version);
        assertThat(h.staff(h.drHaddad).active()).isFalse();
    }

    @Test
    void aDeactivatedAccountCanDoNothing() {
        StaffId nurse = h.staffAdmin.create(h.admin, "t.new", "Temp Nurse", Role.NURSE);
        h.staffAdmin.deactivate(h.admin, nurse, 0);
        denied(() -> h.patients.search(nurse, "Lina"));
        denied(() -> h.procedures.worklist(nurse));
    }

    @Test
    void administratorsCannotLockThemselvesOut() {
        rule(BusinessRule.SELF_DEACTIVATION, () -> h.staffAdmin.deactivate(h.admin, h.admin, 0));
    }

    @Test
    void onlyAdministratorsManageStaff() {
        denied(() -> h.staffAdmin.create(h.drHaddad, "x.doctor", "X", Role.DOCTOR));
        denied(() -> h.staffAdmin.assignToWard(h.nurseMed, h.nurseMed, 1, h.surg));
        denied(() -> h.staffAdmin.list(h.nurseMed));
    }

    @Test
    void unassigningANurseEndsTheirAccessToThatWardsPatients() {
        var lina = h.registerPatient("Lina", "Haddad");
        h.admitToMed(lina, 0);
        h.patients.record(h.nurseMed, lina);
        h.staffAdmin.unassignFromWard(h.admin, h.nurseMed, h.staff(h.nurseMed).version(), h.med);
        denied(() -> h.patients.record(h.nurseMed, lina));
        assertThat(h.procedures.worklist(h.nurseMed)).isEmpty();
    }
}
