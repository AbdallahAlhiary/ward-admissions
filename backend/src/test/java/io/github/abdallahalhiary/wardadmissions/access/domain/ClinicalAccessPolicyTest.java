package io.github.abdallahalhiary.wardadmissions.access.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The access rules as a table. Each row: who, their relationship to the patient, and what they may do (view record,
 * direct care, transfer, perform procedures).
 */
class ClinicalAccessPolicyTest {

    static final WardId MED = WardId.random();
    static final WardId SURG = WardId.random();

    static final StaffId ATTENDING = StaffId.random();
    static final StaffId PAST_ATTENDING = StaffId.random();

    /** Patient currently on MED under ATTENDING, previously attended by PAST_ATTENDING. */
    static final CareContext ON_MED =
            new CareContext(Optional.of(MED), Optional.of(ATTENDING), Set.of(ATTENDING, PAST_ATTENDING));

    /** Patient discharged; ATTENDING attended the last admission. */
    static final CareContext DISCHARGED = new CareContext(Optional.empty(), Optional.empty(), Set.of(ATTENDING));

    static StaffMember staff(StaffId id, Role role, WardId... wards) {
        return new StaffMember(id, "u" + Math.abs(id.hashCode()), "Name", role, true, Set.of(wards), 0);
    }

    static Stream<Arguments> table() {
        return Stream.of(
                // who                                                   context      view   direct transfer perform
                Arguments.of("admin", staff(StaffId.random(), Role.ADMIN), ON_MED, false, false, false, false),
                Arguments.of("attending doctor", staff(ATTENDING, Role.DOCTOR), ON_MED, true, true, true, true),
                Arguments.of(
                        "doctor on the ward",
                        staff(StaffId.random(), Role.DOCTOR, MED),
                        ON_MED,
                        true,
                        true,
                        true,
                        true),
                Arguments.of(
                        "doctor on another ward",
                        staff(StaffId.random(), Role.DOCTOR, SURG),
                        ON_MED,
                        false,
                        false,
                        false,
                        false),
                Arguments.of(
                        "doctor who attended an earlier stay",
                        staff(PAST_ATTENDING, Role.DOCTOR),
                        ON_MED,
                        true,
                        false,
                        false,
                        false),
                Arguments.of(
                        "nurse on the ward", staff(StaffId.random(), Role.NURSE, MED), ON_MED, true, false, true, true),
                Arguments.of(
                        "nurse on another ward",
                        staff(StaffId.random(), Role.NURSE, SURG),
                        ON_MED,
                        false,
                        false,
                        false,
                        false),
                Arguments.of(
                        "attending after discharge",
                        staff(ATTENDING, Role.DOCTOR),
                        DISCHARGED,
                        true,
                        false,
                        false,
                        false),
                Arguments.of(
                        "ward nurse after discharge",
                        staff(StaffId.random(), Role.NURSE, MED),
                        DISCHARGED,
                        false,
                        false,
                        false,
                        false),
                Arguments.of(
                        "doctor on ward after discharge",
                        staff(StaffId.random(), Role.DOCTOR, MED),
                        DISCHARGED,
                        false,
                        false,
                        false,
                        false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("table")
    void accessTable(
            String who,
            StaffMember staff,
            CareContext care,
            boolean view,
            boolean direct,
            boolean transfer,
            boolean perform) {
        assertThat(ClinicalAccessPolicy.canViewRecord(staff, care)).as("view").isEqualTo(view);
        assertThat(ClinicalAccessPolicy.canDirectCare(staff, care))
                .as("direct care")
                .isEqualTo(direct);
        assertThat(ClinicalAccessPolicy.canTransfer(staff, care)).as("transfer").isEqualTo(transfer);
        assertThat(ClinicalAccessPolicy.canPerformProcedures(staff, care))
                .as("perform")
                .isEqualTo(perform);

        StaffMember inactive = staff.deactivate();
        assertThat(ClinicalAccessPolicy.canViewRecord(inactive, care))
                .as("inactive view")
                .isFalse();
        assertThat(ClinicalAccessPolicy.canTransfer(inactive, care))
                .as("inactive transfer")
                .isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("table")
    void aPatientWhoWasNeverAdmittedIsOpenToEveryClinicianAndNoAdministrator(String who, StaffMember staff) {
        CareContext neverAdmitted = new CareContext(Optional.empty(), Optional.empty(), Set.of());
        assertThat(ClinicalAccessPolicy.canViewRecord(staff, neverAdmitted))
                .isEqualTo(staff.role().isClinical());
        assertThat(ClinicalAccessPolicy.canViewRecord(staff.deactivate(), neverAdmitted))
                .isFalse();
        assertThat(ClinicalAccessPolicy.canDirectCare(staff, neverAdmitted)).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("table")
    void roleLevelPermissions(String who, StaffMember staff) {
        assertThat(ClinicalAccessPolicy.canAdmit(staff)).isEqualTo(staff.role() == Role.DOCTOR);
        assertThat(ClinicalAccessPolicy.canAdminister(staff)).isEqualTo(staff.role() == Role.ADMIN);
        assertThat(ClinicalAccessPolicy.canRegisterAndSearchPatients(staff)).isEqualTo(staff.role() != Role.ADMIN);
        assertThat(ClinicalAccessPolicy.canManageBed(staff, MED))
                .isEqualTo(staff.role() == Role.ADMIN || (staff.role() == Role.NURSE && staff.worksOn(MED)));
    }
}
