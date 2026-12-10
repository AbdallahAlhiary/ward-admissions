package io.github.abdallahalhiary.wardadmissions.patient.application;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.conflict;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.denied;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PatientServiceTest {

    final Hospital h = new Hospital();
    static final LocalDate BORN = LocalDate.of(1975, 11, 30);

    RegisterPatient lina(boolean confirmed) {
        return new RegisterPatient("Lina", "Haddad", BORN, Sex.FEMALE, "+962 7 9000 0001", confirmed);
    }

    @Test
    void registrationAssignsSequentialHospitalNumbers() {
        PatientId a = h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(false));
        PatientId b = h.registerPatient("Sami", "Khoury");
        String first = h.read(() -> h.patientRepo.findById(a))
                .orElseThrow()
                .hospitalNumber()
                .value();
        String second = h.read(() -> h.patientRepo.findById(b))
                .orElseThrow()
                .hospitalNumber()
                .value();
        assertThat(first).startsWith("WA-0000001-");
        assertThat(second).startsWith("WA-0000002-");
        assertThat(h.audit(AuditAction.PATIENT_REGISTERED)).hasSize(2);
    }

    @Test
    void probableDuplicatesAreCaughtDespiteSpellingOfCaseAndAccents() {
        h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(false));
        RegisterPatient variant = new RegisterPatient(" LÍNA ", "haddad", BORN, Sex.FEMALE, null, false);
        assertThatThrownBy(() -> h.patients.register(h.drHaddad, IdempotencyKey.random(), variant))
                .isInstanceOfSatisfying(BusinessRuleException.class, e -> {
                    assertThat(e.rule()).isEqualTo(BusinessRule.POSSIBLE_DUPLICATE_PATIENT);
                    assertThat(e.getMessage()).contains("WA-0000001-");
                });
    }

    @Test
    void aConfirmedDifferentPersonWithTheSameNameAndBirthdayIsRegistered() {
        h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(false));
        PatientId twin = h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(true));
        assertThat(twin).isNotNull();
        assertThat(h.audit(AuditAction.PATIENT_REGISTERED).getLast().details())
                .containsEntry("confirmedNotDuplicate", "true");
    }

    @Test
    void sameNameDifferentBirthdayIsNotADuplicate() {
        h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(false));
        h.patients.register(
                h.nurseMed,
                IdempotencyKey.random(),
                new RegisterPatient("Lina", "Haddad", BORN.plusDays(1), Sex.FEMALE, null, false));
    }

    @Test
    void retriedRegistrationIsStoredOnce() {
        IdempotencyKey key = IdempotencyKey.random();
        PatientId first = h.patients.register(h.nurseMed, key, lina(false));
        PatientId again = h.patients.register(h.nurseMed, key, lina(false));
        assertThat(again).isEqualTo(first);
        conflict(
                ConflictException.Reason.IDEMPOTENCY_KEY_REUSED,
                () -> h.patients.register(
                        h.nurseMed, key, new RegisterPatient("Other", "Person", BORN, Sex.MALE, null, false)));
    }

    @Test
    void administratorsDoNotRegisterOrSearchPatients() {
        denied(() -> h.patients.register(h.admin, IdempotencyKey.random(), lina(false)));
        denied(() -> h.patients.search(h.admin, "Lina"));
    }

    @Test
    void searchByNameWordsOrHospitalNumber() {
        h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(false));
        h.registerPatient("Lina", "Mansour");
        h.registerPatient("Omar", "Haddad");
        assertThat(h.patients.search(h.nurseSurg, "lina")).hasSize(2);
        assertThat(h.patients.search(h.nurseSurg, "had lin"))
                .singleElement()
                .satisfies(p -> assertThat(p.familyName()).isEqualTo("Haddad"));
        String number = h.patients.search(h.nurseSurg, "omar").getFirst().hospitalNumber();
        assertThat(h.patients.search(h.drNasser, number.toLowerCase()))
                .singleElement()
                .satisfies(p -> assertThat(p.givenName()).isEqualTo("Omar"));
        invalid("query", () -> h.patients.search(h.nurseMed, " a "));
        invalid("hospitalNumber", () -> h.patients.search(h.nurseMed, "WA-0000003-0"));
    }

    @Test
    void theRecordIsVisibleOnlyToStaffCaringForThePatientAndEachViewIsAudited() {
        PatientId patient = h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(false));
        // Registered but never admitted: there is no clinical record yet, only the registration, which any
        // clinician may open and correct. Administrators still see none of it.
        assertThat(h.patients.record(h.nurseSurg, patient).admissions()).isEmpty();
        denied(() -> h.patients.record(h.admin, patient));
        AdmissionId id = h.admitToMed(patient, 0);

        assertThat(h.patients.record(h.nurseMed, patient).admissions()).hasSize(1);
        assertThat(h.patients.record(h.drHaddad, patient).patient().id()).isEqualTo(patient);
        denied(() -> h.patients.record(h.nurseSurg, patient));
        denied(() -> h.patients.record(h.drNasser, patient));
        denied(() -> h.patients.record(h.admin, patient));
        assertThat(h.audit(AuditAction.PATIENT_RECORD_VIEWED)).hasSize(3);
        assertThat(h.audit(AuditAction.ACCESS_DENIED)).hasSize(4);

        h.admissions.discharge(
                h.drHaddad,
                IdempotencyKey.random(),
                new DischargePatient(id, 0, DischargeDisposition.HOME, null, false));
        // After discharge the attending doctor keeps read access to the history; the ward nurse does not.
        h.patients.record(h.drHaddad, patient);
        denied(() -> h.patients.record(h.nurseMed, patient));
    }

    @Test
    void changingDetailsNeedsAccessAndTheCurrentVersion() {
        PatientId patient = h.patients.register(h.nurseMed, IdempotencyKey.random(), lina(false));
        h.admitToMed(patient, 0);
        h.patients.changeDetails(h.nurseMed, patient, 0, "Lina", "Haddad-Saleh", BORN, Sex.FEMALE, null);
        assertThat(h.audit(AuditAction.PATIENT_DETAILS_CHANGED))
                .singleElement()
                .satisfies(e -> assertThat(e.details()).containsEntry("fields", "familyName,phone"));
        conflict(
                ConflictException.Reason.STALE_VERSION,
                () -> h.patients.changeDetails(h.nurseMed, patient, 0, "Lina", "Haddad", BORN, Sex.FEMALE, null));
        denied(() -> h.patients.changeDetails(h.nurseSurg, patient, 1, "X", "Y", BORN, Sex.FEMALE, null));
        // The audit trail records which fields changed, never the values.
        assertThat(h.auditTrail())
                .allSatisfy(e -> assertThat(e.details().values())
                        .noneMatch(v -> v.contains("Haddad-Saleh") || v.contains("+962")));
    }
}
