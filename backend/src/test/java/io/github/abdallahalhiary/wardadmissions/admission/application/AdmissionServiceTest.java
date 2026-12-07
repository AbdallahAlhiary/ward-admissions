package io.github.abdallahalhiary.wardadmissions.admission.application;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.conflict;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.denied;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.OrderStatus;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import io.github.abdallahalhiary.wardadmissions.support.memory.InMemoryStore;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import java.time.Duration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class AdmissionServiceTest {

    final Hospital h = new Hospital();
    final PatientId lina = h.registerPatient("Lina", "Haddad");
    final PatientId sami = h.registerPatient("Sami", "Khoury");

    AdmitPatient admitCommand(PatientId patient, BedId bed) {
        return new AdmitPatient(
                patient, h.med, bed, h.drHaddad, "Pneumonia", h.today().plusDays(4));
    }

    @Nested
    class Admitting {

        @Test
        void admitsToTheChosenBedAndRecordsWhoDidIt() {
            AdmissionId id =
                    h.admissions.admit(h.drNasser, IdempotencyKey.random(), admitCommand(lina, h.medBeds.get(1)));
            Admission a = h.admission(id);
            assertThat(a.currentBed()).isEqualTo(h.medBeds.get(1));
            assertThat(a.attendingDoctorId()).isEqualTo(h.drHaddad);
            assertThat(a.admittedBy()).isEqualTo(h.drNasser);
            assertThat(a.admittedAt()).isEqualTo(h.clock.instant());
            assertThat(h.audit(AuditAction.PATIENT_ADMITTED)).singleElement().satisfies(e -> {
                assertThat(e.actorId()).isEqualTo(h.drNasser);
                assertThat(e.patientId()).isEqualTo(lina);
                assertThat(e.details()).containsEntry("ward", "MED").containsEntry("bed", "M-2");
            });
        }

        @Test
        void withoutABedTakesAnyFreeBedOnTheWard() {
            h.admitToMed(lina, 0);
            AdmissionId id = h.admissions.admit(h.drHaddad, IdempotencyKey.random(), admitCommand(sami, null));
            assertThat(h.admission(id).currentBed()).isIn(h.medBeds).isNotEqualTo(h.medBeds.get(0));
        }

        @Test
        void aPatientCannotHoldTwoActiveAdmissions() {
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
        void anOccupiedBedCannotBeTakenTwice() {
            h.admitToMed(lina, 0);
            rule(BusinessRule.BED_OCCUPIED, () -> h.admitToMed(sami, 0));
        }

        @Test
        void bedMustBeInServiceAndOnTheNamedWard() {
            h.wards.takeBedOutOfService(h.admin, h.medBeds.get(2), 0, "Deep clean");
            rule(BusinessRule.BED_OUT_OF_SERVICE, () -> h.admitToMed(lina, 2));
            rule(
                    BusinessRule.BED_NOT_IN_WARD,
                    () -> h.admissions.admit(
                            h.drHaddad, IdempotencyKey.random(), admitCommand(lina, h.surgBeds.get(0))));
        }

        @Test
        void aFullWardSaysSo() {
            for (int i = 0; i < 4; i++) {
                h.admitToMed(h.registerPatient("P" + i, "Full"), i);
            }
            rule(
                    BusinessRule.NO_FREE_BED,
                    () -> h.admissions.admit(h.drHaddad, IdempotencyKey.random(), admitCommand(lina, null)));
        }

        @Test
        void outOfServiceBedsAreSkippedWhenChoosingAutomatically() {
            for (int i = 0; i < 3; i++) {
                h.wards.takeBedOutOfService(h.admin, h.medBeds.get(i), 0, "Repairs");
            }
            AdmissionId id = h.admissions.admit(h.drHaddad, IdempotencyKey.random(), admitCommand(lina, null));
            assertThat(h.admission(id).currentBed()).isEqualTo(h.medBeds.get(3));
        }

        @Test
        void theAttendingDoctorMustBeAnActiveDoctor() {
            rule(
                    BusinessRule.ATTENDING_MUST_BE_ACTIVE_DOCTOR,
                    () -> h.admissions.admit(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new AdmitPatient(lina, h.med, null, h.nurseMed, "x", h.today())));
            StaffId retired = h.staffAdmin.create(h.admin, "z.retired", "Dr Retired", Role.DOCTOR);
            h.staffAdmin.deactivate(h.admin, retired, 0);
            rule(
                    BusinessRule.ATTENDING_MUST_BE_ACTIVE_DOCTOR,
                    () -> h.admissions.admit(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new AdmitPatient(lina, h.med, null, retired, "x", h.today())));
        }

        @Test
        void onlyDoctorsAdmit() {
            denied(() -> h.admissions.admit(h.nurseMed, IdempotencyKey.random(), admitCommand(lina, null)));
            denied(() -> h.admissions.admit(h.admin, IdempotencyKey.random(), admitCommand(lina, null)));
            assertThat(h.audit(AuditAction.ACCESS_DENIED)).hasSize(2);
        }

        @Test
        void unknownReferencesAreNotFound() {
            assertThatThrownBy(() -> h.admissions.admit(
                            h.drHaddad, IdempotencyKey.random(), admitCommand(PatientId.random(), null)))
                    .isInstanceOf(NotFoundException.class);
            invalid(
                    "wardId",
                    () -> h.admissions.admit(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new AdmitPatient(lina, null, null, h.drHaddad, "x", h.today())));
        }
    }

    @Nested
    class RepeatedRequests {

        @Test
        void theSameKeyAdmitsOnceAndReturnsTheSameAdmission() {
            IdempotencyKey key = IdempotencyKey.random();
            AdmissionId first = h.admissions.admit(h.drHaddad, key, admitCommand(lina, null));
            AdmissionId again = h.admissions.admit(h.drHaddad, key, admitCommand(lina, null));
            assertThat(again).isEqualTo(first);
            assertThat(h.audit(AuditAction.PATIENT_ADMITTED)).hasSize(1);
        }

        @Test
        void reusingAKeyForADifferentRequestIsRefused() {
            IdempotencyKey key = IdempotencyKey.random();
            h.admissions.admit(h.drHaddad, key, admitCommand(lina, null));
            conflict(
                    ConflictException.Reason.IDEMPOTENCY_KEY_REUSED,
                    () -> h.admissions.admit(h.drHaddad, key, admitCommand(sami, null)));
        }

        @Test
        void keysBelongToOneUser() {
            IdempotencyKey key = IdempotencyKey.random();
            h.admissions.admit(h.drHaddad, key, admitCommand(lina, null));
            // Another doctor using the same key value is a different request, not a replay of Dr Haddad's.
            AdmissionId other = h.admissions.admit(h.drNasser, key, admitCommand(sami, null));
            assertThat(h.admission(other).patientId()).isEqualTo(sami);
        }

        @Test
        void aFailedAttemptDoesNotUseUpTheKey() {
            IdempotencyKey key = IdempotencyKey.random();
            h.admitToMed(sami, 0);
            rule(
                    BusinessRule.BED_OCCUPIED,
                    () -> h.admissions.admit(h.drHaddad, key, admitCommand(lina, h.medBeds.get(0))));
            h.admissions.discharge(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new DischargePatient(
                            h.store
                                    .read(() -> h.admissionRepo.findActiveByPatient(sami))
                                    .orElseThrow()
                                    .id(),
                            0,
                            DischargeDisposition.HOME,
                            null,
                            false));
            AdmissionId admitted = h.admissions.admit(h.drHaddad, key, admitCommand(lina, h.medBeds.get(0)));
            assertThat(h.admission(admitted).currentBed()).isEqualTo(h.medBeds.get(0));
        }
    }

    @Nested
    class Transfers {

        @Test
        void nurseOnTheWardMovesThePatient() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.clock.advance(Duration.ofHours(3));
            h.admissions.transfer(
                    h.nurseMed,
                    IdempotencyKey.random(),
                    new TransferPatient(id, 0, h.surg, h.surgBeds.get(1), "Post-op care"));
            Admission a = h.admission(id);
            assertThat(a.currentWard()).isEqualTo(h.surg);
            assertThat(a.currentBed()).isEqualTo(h.surgBeds.get(1));
            assertThat(a.version()).isEqualTo(1);
            assertThat(h.audit(AuditAction.PATIENT_TRANSFERRED))
                    .singleElement()
                    .satisfies(e -> assertThat(e.details())
                            .containsEntry("fromBed", "M-1")
                            .containsEntry("toBed", "S-2"));
            // The old bed is free again at once.
            h.admitToMed(sami, 0);
        }

        @Test
        void nurseLosesAccessOnceThePatientLeavesTheirWard() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.admissions.transfer(
                    h.nurseMed, IdempotencyKey.random(), new TransferPatient(id, 0, h.surg, null, "Post-op care"));
            denied(() -> h.admissions.transfer(
                    h.nurseMed, IdempotencyKey.random(), new TransferPatient(id, 1, h.med, null, "Back")));
            denied(() -> h.patients.record(h.nurseMed, lina));
            h.patients.record(h.nurseSurg, lina);
        }

        @Test
        void nurseOnAnotherWardCannotMoveThePatient() {
            AdmissionId id = h.admitToMed(lina, 0);
            denied(() -> h.admissions.transfer(
                    h.nurseSurg, IdempotencyKey.random(), new TransferPatient(id, 0, h.surg, null, "x")));
        }

        @Test
        void targetBedRules() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.admitToMed(sami, 1);
            rule(
                    BusinessRule.BED_OCCUPIED,
                    () -> h.admissions.transfer(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new TransferPatient(id, 0, h.med, h.medBeds.get(1), "x")));
            rule(
                    BusinessRule.TRANSFER_TO_SAME_BED,
                    () -> h.admissions.transfer(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new TransferPatient(id, 0, h.med, h.medBeds.get(0), "x")));
            h.wards.takeBedOutOfService(h.admin, h.medBeds.get(2), 0, "Cleaning");
            rule(
                    BusinessRule.BED_OUT_OF_SERVICE,
                    () -> h.admissions.transfer(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new TransferPatient(id, 0, h.med, h.medBeds.get(2), "x")));
        }

        @Test
        void aTransferBasedOnAnOldVersionIsRefused() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.admissions.changeExpectedDischarge(h.drHaddad, id, 0, h.today().plusDays(9));
            conflict(
                    ConflictException.Reason.STALE_VERSION,
                    () -> h.admissions.transfer(
                            h.nurseMed, IdempotencyKey.random(), new TransferPatient(id, 0, h.med, null, "x")));
        }
    }

    @Nested
    class CarePlan {

        @Test
        void attendingDoctorExtendsTheStay() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.admissions.changeExpectedDischarge(h.drHaddad, id, 0, h.today().plusDays(10));
            assertThat(h.admission(id).expectedDischargeDate())
                    .isEqualTo(h.today().plusDays(10));
            assertThat(h.audit(AuditAction.EXPECTED_DISCHARGE_CHANGED)).hasSize(1);
        }

        @Test
        void nursesAndUnrelatedDoctorsCannotChangeThePlan() {
            AdmissionId id = h.admitToMed(lina, 0);
            denied(() -> h.admissions.changeExpectedDischarge(
                    h.nurseMed, id, 0, h.today().plusDays(10)));
            denied(() -> h.admissions.changeExpectedDischarge(
                    h.drNasser, id, 0, h.today().plusDays(10)));
        }

        @Test
        void handingOverToAnotherDoctorGivesThemTheCarePlan() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.admissions.changeAttendingDoctor(h.drHaddad, id, 0, h.drNasser);
            h.admissions.changeExpectedDischarge(h.drNasser, id, 1, h.today().plusDays(7));
            rule(
                    BusinessRule.ATTENDING_MUST_BE_ACTIVE_DOCTOR,
                    () -> h.admissions.changeAttendingDoctor(h.drNasser, id, 2, h.nurseMed));
        }
    }

    @Nested
    class Discharging {

        @Test
        void dischargeFreesTheBedForTheNextPatient() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.clock.advance(Duration.ofDays(2));
            h.admissions.discharge(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new DischargePatient(id, 0, DischargeDisposition.HOME, "Recovered", false));
            Admission a = h.admission(id);
            assertThat(a.isActive()).isFalse();
            assertThat(a.discharge().at()).isEqualTo(h.clock.instant());
            assertThat(a.discharge().by()).isEqualTo(h.drHaddad);
            h.admitToMed(sami, 0);
            // ...and the patient can be admitted again later.
            h.admitToMed(lina, 1);
        }

        @Test
        void refusedWhileProceduresArePending() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.procedures.order(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new OrderProcedure(id, "BLOOD-CBC", Priority.ROUTINE, null, null));
            rule(
                    BusinessRule.PENDING_PROCEDURES,
                    () -> h.admissions.discharge(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new DischargePatient(id, 0, DischargeDisposition.HOME, null, false)));
            assertThat(h.admission(id).isActive()).isTrue();
        }

        @Test
        void canCancelPendingProceduresInTheSameStep() {
            AdmissionId id = h.admitToMed(lina, 0);
            ProcedureOrderId cbc = h.procedures.order(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new OrderProcedure(id, "BLOOD-CBC", Priority.ROUTINE, null, null));
            h.admissions.discharge(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new DischargePatient(id, 0, DischargeDisposition.OTHER_FACILITY, null, true));
            assertThat(h.order(cbc).status()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(h.order(cbc).closingNote()).isEqualTo("Cancelled at discharge");
            assertThat(h.audit(AuditAction.PATIENT_DISCHARGED))
                    .singleElement()
                    .satisfies(e -> assertThat(e.details()).containsEntry("proceduresCancelled", "1"));
        }

        @Test
        void nothingChangesAfterDischarge() {
            AdmissionId id = h.admitToMed(lina, 0);
            h.admissions.discharge(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new DischargePatient(id, 0, DischargeDisposition.HOME, null, false));
            rule(
                    BusinessRule.ADMISSION_NOT_ACTIVE,
                    () -> h.admissions.discharge(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new DischargePatient(id, 1, DischargeDisposition.HOME, null, false)));
            // The ward link ends at discharge, so a ward nurse no longer has any access at all.
            denied(() -> h.admissions.transfer(
                    h.nurseMed, IdempotencyKey.random(), new TransferPatient(id, 1, h.med, null, "x")));
        }

        @Test
        void aDoubleClickedDischargeHappensOnce() {
            AdmissionId id = h.admitToMed(lina, 0);
            IdempotencyKey key = IdempotencyKey.random();
            DischargePatient command = new DischargePatient(id, 0, DischargeDisposition.HOME, null, false);
            h.admissions.discharge(h.drHaddad, key, command);
            h.admissions.discharge(h.drHaddad, key, command);
            assertThat(h.audit(AuditAction.PATIENT_DISCHARGED)).hasSize(1);
        }
    }

    @Nested
    class Failures {

        @Test
        void ifTheAuditWriteFailsTheAdmissionIsNotStored() {
            h.store.failWhen(op -> op.equals("audit:PATIENT_ADMITTED"));
            IdempotencyKey key = IdempotencyKey.random();
            assertThatThrownBy(() -> h.admissions.admit(h.drHaddad, key, admitCommand(lina, h.medBeds.get(0))))
                    .isInstanceOf(InMemoryStore.InjectedFailure.class);
            h.store.failWhen(op -> false);

            assertThat(h.store.read(() -> h.admissionRepo.findActiveByPatient(lina)))
                    .isEmpty();
            assertThat(h.occupiedBeds()).isEmpty();
            // The retry with the same key succeeds: the failed attempt left nothing behind.
            AdmissionId id = h.admissions.admit(h.drHaddad, key, admitCommand(lina, h.medBeds.get(0)));
            assertThat(h.admission(id).currentBed()).isEqualTo(h.medBeds.get(0));
        }

        @Test
        void ifDischargeFailsHalfwayTheCancelledProceduresComeBack() {
            AdmissionId id = h.admitToMed(lina, 0);
            ProcedureOrderId cbc = h.procedures.order(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new OrderProcedure(id, "BLOOD-CBC", Priority.ROUTINE, null, null));
            h.store.failWhen(op -> op.equals("update:admission"));
            assertThatThrownBy(() -> h.admissions.discharge(
                            h.drHaddad,
                            IdempotencyKey.random(),
                            new DischargePatient(id, 0, DischargeDisposition.HOME, null, true)))
                    .isInstanceOf(InMemoryStore.InjectedFailure.class);
            h.store.failWhen(op -> false);

            assertThat(h.order(cbc).status()).isEqualTo(OrderStatus.PENDING);
            assertThat(h.admission(id).isActive()).isTrue();
            assertThat(h.audit(AuditAction.PROCEDURE_CANCELLED)).isEmpty();
        }

        @Test
        void aDeniedAttemptIsAuditedEvenThoughNothingElseIsStored() {
            AdmissionId id = h.admitToMed(lina, 0);
            denied(() -> h.admissions.discharge(
                    h.nurseSurg,
                    IdempotencyKey.random(),
                    new DischargePatient(id, 0, DischargeDisposition.HOME, null, false)));
            assertThat(h.audit(AuditAction.ACCESS_DENIED)).singleElement().satisfies(e -> {
                assertThat(e.actorId()).isEqualTo(h.nurseSurg);
                assertThat(e.patientId()).isEqualTo(lina);
                assertThat(e.details()).containsEntry("action", "discharge patients");
            });
            assertThat(h.admission(id).isActive()).isTrue();
        }
    }
}
