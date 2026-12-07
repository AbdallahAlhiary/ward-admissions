package io.github.abdallahalhiary.wardadmissions.legacy;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.denied;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * One test per defect found when the original Smart Care submission was audited (docs/legacy-audit.md), showing what
 * the new core does instead. The original code is untouched in legacy/smart-care.
 */
class SmartCareDefectRegressionTest {

    final Hospital h = new Hospital();
    final PatientId lina = h.registerPatient("Lina", "Haddad");

    @Test
    @DisplayName("Smart Care admitted the same patient three times across two rooms")
    void samePatientCannotBeAdmittedTwice() {
        h.admitToMed(lina, 0);
        rule(BusinessRule.PATIENT_ALREADY_ADMITTED, () -> h.admitToMed(lina, 1));
        rule(
                BusinessRule.PATIENT_ALREADY_ADMITTED,
                () -> h.admissions.admit(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new AdmitPatient(lina, h.surg, null, h.drHaddad, "x", h.today())));
    }

    @Test
    @DisplayName("Smart Care accepted an end date before the start date, and day 40 of month 13")
    void datesAreRealAndInOrder() {
        // Admission and discharge times come from the server clock; only the planned discharge date is entered.
        invalid(
                "expectedDischargeDate",
                () -> h.admissions.admit(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new AdmitPatient(
                                lina, h.med, null, h.drHaddad, "x", h.today().minusDays(1))));
        // A typed "40/13" never reaches the core: LocalDate cannot represent it, and the web layer rejects it as 400.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> LocalDate.of(2026, 13, 40))
                .isInstanceOf(java.time.DateTimeException.class);
    }

    @Test
    @DisplayName("Smart Care accepted rooms with capacity 0 or -3")
    void capacityIsTheBedsThatExist() {
        var room = h.wards.addRoom(h.admin, h.med, "Empty room");
        assertThat(h.store.read(() -> h.wardRepo.bedsInWard(h.med))).hasSize(4);
        invalid("label", () -> h.wards.addBed(h.admin, room, " "));
    }

    @Test
    @DisplayName("Smart Care let a procedure be marked done after discharge, and done twice")
    void proceduresCloseOnceAndOnlyDuringTheStay() {
        AdmissionId id = h.admitToMed(lina, 0);
        ProcedureOrderId cbc = h.procedures.order(
                h.drHaddad, IdempotencyKey.random(), new OrderProcedure(id, "BLOOD-CBC", Priority.ROUTINE, null, null));
        h.procedures.complete(h.nurseMed, IdempotencyKey.random(), cbc, 0, null);
        rule(
                BusinessRule.PROCEDURE_NOT_PENDING,
                () -> h.procedures.complete(h.nurseMed, IdempotencyKey.random(), cbc, 1, null));

        ProcedureOrderId xray = h.procedures.order(
                h.drHaddad,
                IdempotencyKey.random(),
                new OrderProcedure(id, "XRAY-CHEST", Priority.ROUTINE, null, null));
        h.admissions.discharge(
                h.drHaddad,
                IdempotencyKey.random(),
                new DischargePatient(id, 0, DischargeDisposition.HOME, null, true));
        rule(
                BusinessRule.ADMISSION_NOT_ACTIVE,
                () -> h.procedures.complete(h.drHaddad, IdempotencyKey.random(), xray, 1, null));
    }

    @Test
    @DisplayName("Smart Care had no login: the user typed in which doctor they were")
    void theActorIsAStaffIdentityNotAnInput() {
        // Every service takes the acting staff id first; in Stage 3 it comes only from the authenticated session.
        // Here: a nurse cannot act as a doctor by naming one as attending, and unknown ids are refused outright.
        denied(() -> h.admissions.admit(
                h.nurseMed, IdempotencyKey.random(), new AdmitPatient(lina, h.med, null, h.drHaddad, "x", h.today())));
        denied(() -> h.patients.search(io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId.random(), "x"));
    }

    @Test
    @DisplayName("Smart Care crashed on non-numeric input")
    void badInputIsATypedErrorNotACrash() {
        invalid("givenName", () -> h.registerPatient("", "Haddad"));
        invalid(
                "code",
                () -> h.procedures.order(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new OrderProcedure(h.admitToMed(lina, 0), "x ray!", Priority.ROUTINE, null, null)));
    }
}
