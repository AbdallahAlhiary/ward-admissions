package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Attempts to reach someone else's records by editing what the browser sends: ids in the URL, identity fields in the
 * body, ids of the wrong kind, and request keys borrowed from another user. The matrix test covers who may call what;
 * this covers what a caller who is allowed some things can do by changing the request.
 */
class RecordBoundariesApiTest extends ApiTest {

    @Test
    void identityAndRoleFieldsAddedToABodyChangeNothing() {
        ApiClient nurse = nurseMed();
        Map<String, Object> body = new HashMap<>(patient("Rami", "Saad"));
        body.put("actorId", h.admin.value().toString());
        body.put("staffId", h.admin.value().toString());
        body.put("registeredBy", h.admin.value().toString());
        body.put("role", "ADMIN");

        UUID id = nurse.postOnce("/api/v1/patients", body).expect(201).id();

        AuditEvent registered = h.audit(AuditAction.PATIENT_REGISTERED).stream()
                .filter(e -> e.subjectId().equals(id.toString()))
                .findFirst()
                .orElseThrow();
        assertThat(registered.actorId()).isEqualTo(h.nurseMed);
        JsonNode me = nurse.get("/api/v1/auth/me").expect(200).json();
        assertThat(me.get("role").asString()).isEqualTo("NURSE");
        assertThat(nurse.get("/api/v1/audit").status()).isEqualTo(403);
        // Headers a naive backend might trust are ignored as well.
        assertThat(nurse.get("/api/v1/audit", "X-User-Id", h.admin.value().toString(), "X-Role", "ADMIN")
                        .status())
                .isEqualTo(403);
    }

    @Test
    void swappingInIdsFromAnotherWardIsRefusedAndChangesNothing() {
        PatientId omar = h.registerPatient("Omar", "Khalil");
        AdmissionId surgAdmission = admitToSurg(omar);
        ProcedureOrderId surgOrder = h.procedures.order(
                h.drNasser,
                IdempotencyKey.random(),
                new OrderProcedure(surgAdmission, "BLOOD-CBC", Priority.ROUTINE, null, null));
        long admissionVersion = h.admission(surgAdmission).version();
        long orderVersion = h.order(surgOrder).version();
        ApiClient medNurse = nurseMed();
        ApiClient medDoctor = drHaddad();

        List<ApiClient.Response> attempts = List.of(
                medNurse.get("/api/v1/patients/" + omar),
                medNurse.put("/api/v1/patients/" + omar, Map.of("expectedVersion", 0, "phone", "0790000000")),
                medNurse.get("/api/v1/admissions/" + surgAdmission),
                medNurse.postOnce(
                        "/api/v1/procedure-orders/" + surgOrder + "/complete",
                        Map.of("expectedVersion", orderVersion, "outcomeNote", "done")),
                medDoctor.postOnce(
                        "/api/v1/admissions/" + surgAdmission + "/transfer",
                        Map.of("expectedVersion", admissionVersion, "wardId", h.med.value())),
                medDoctor.postOnce(
                        "/api/v1/admissions/" + surgAdmission + "/discharge",
                        Map.of("expectedVersion", admissionVersion, "disposition", "HOME")),
                medDoctor.postOnce(
                        "/api/v1/procedure-orders/" + surgOrder + "/cancel",
                        Map.of("expectedVersion", orderVersion, "reason", "not needed")));

        assertThat(attempts).allSatisfy(r -> {
            assertThat(r.status()).as(r.body()).isEqualTo(403);
            assertThat(r.body()).doesNotContain("Omar", "Khalil");
        });
        assertThat(h.admission(surgAdmission).version()).isEqualTo(admissionVersion);
        assertThat(h.order(surgOrder).version()).isEqualTo(orderVersion);
        assertThat(medNurse.get("/api/v1/admissions").expect(200).body()).doesNotContain("Omar");
        assertThat(medNurse.get("/api/v1/worklist").expect(200).body()).doesNotContain("Omar");
    }

    @Test
    void aRegistrationMistakeCanBeCorrectedByAnyClinicianUntilTheFirstAdmission() {
        UUID id = nurseSurg()
                .postOnce("/api/v1/patients", patient("Samer", "Odehh"))
                .expect(201)
                .id();
        Map<String, Object> corrected = new HashMap<>(patient("Samer", "Odeh"));
        corrected.put("expectedVersion", 0);

        assertThat(admin().put("/api/v1/patients/" + id, corrected).status()).isEqualTo(403);
        assertThat(admin().get("/api/v1/patients/" + id).status()).isEqualTo(403);
        ApiClient otherWardNurse = nurseMed();
        otherWardNurse.put("/api/v1/patients/" + id, corrected).expect(204);
        JsonNode record =
                otherWardNurse.get("/api/v1/patients/" + id).expect(200).json();
        assertThat(record.get("familyName").asString()).isEqualTo("Odeh");
        assertThat(record.get("admissions")).isEmpty();

        admitToSurg(new PatientId(id));
        corrected.put("expectedVersion", 1);
        corrected.put("phone", "+962 7 9000 0000");
        assertThat(otherWardNurse.put("/api/v1/patients/" + id, corrected).status())
                .as("once admitted, only the care team")
                .isEqualTo(403);
        assertThat(otherWardNurse.get("/api/v1/patients/" + id).status()).isEqualTo(403);
    }

    @Test
    void idsOfTheWrongKindOrThatDoNotExistAreNotFound() {
        PatientId lina = h.registerPatient("Lina", "Haddad");
        h.admitToMed(lina, 0);
        ApiClient doctor = drHaddad();

        // Lina's patient id used where an admission id belongs, and an id that names nothing at all.
        assertThat(doctor.get("/api/v1/admissions/" + lina).status()).isEqualTo(404);
        assertThat(doctor.get("/api/v1/patients/" + UUID.randomUUID()).status()).isEqualTo(404);
        assertThat(doctor.get("/api/v1/admissions/not-a-uuid").code()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void bodyIdsThatPointElsewhereAreCheckedAgainstTheRules() {
        PatientId lina = h.registerPatient("Lina", "Haddad");
        AdmissionId admission = h.admitToMed(lina, 0);
        long version = h.admission(admission).version();
        ApiClient doctor = drHaddad();

        // A SURG bed with ward MED: the bed must belong to the ward named.
        assertThat(doctor.postOnce(
                                "/api/v1/admissions/" + admission + "/transfer",
                                Map.of(
                                        "expectedVersion",
                                        version,
                                        "wardId",
                                        h.med.value(),
                                        "bedId",
                                        h.surgBeds.get(0).value()))
                        .code())
                .isEqualTo("BED_NOT_IN_WARD");
        // A nurse or the administrator cannot be made the attending doctor.
        for (UUID notADoctor : List.of(h.nurseMed.value(), h.admin.value())) {
            assertThat(doctor.put(
                                    "/api/v1/admissions/" + admission + "/attending-doctor",
                                    Map.of("expectedVersion", version, "doctorId", notADoctor))
                            .code())
                    .isEqualTo("ATTENDING_MUST_BE_ACTIVE_DOCTOR");
        }
        assertThat(h.admission(admission).version()).isEqualTo(version);
    }

    @Test
    void requestKeysBelongToTheUserWhoSentThem() {
        String key = UUID.randomUUID().toString();
        ApiClient medNurse = nurseMed();
        ApiClient surgNurse = nurseSurg();

        UUID first = medNurse.post("/api/v1/patients", patient("Huda", "Nimer"), "Idempotency-Key", key)
                .expect(201)
                .id();
        UUID replay = medNurse.post("/api/v1/patients", patient("Huda", "Nimer"), "Idempotency-Key", key)
                .expect(201)
                .id();
        assertThat(replay).isEqualTo(first);
        assertThat(medNurse.post("/api/v1/patients", patient("Other", "Person"), "Idempotency-Key", key)
                        .code())
                .isEqualTo("IDEMPOTENCY_KEY_REUSED");

        // Another user sending the same key gets an answer to their own request, never the first user's result.
        ApiClient.Response borrowed = surgNurse.post(
                "/api/v1/patients",
                Map.of(
                        "givenName",
                        "Ziad",
                        "familyName",
                        "Fares",
                        "dateOfBirth",
                        "1964-01-09",
                        "sex",
                        "MALE",
                        "confirmedNotDuplicate",
                        true),
                "Idempotency-Key",
                key);
        assertThat(borrowed.status()).isEqualTo(201);
        assertThat(borrowed.id()).isNotEqualTo(first);
        assertThat(borrowed.body()).doesNotContain("Huda");
    }

    @Test
    void theAdministratorRunsTheWardsWithoutSeeingWhoIsInTheBeds() {
        PatientId lina = h.registerPatient("Lina", "Haddad");
        h.admitToMed(lina, 0);
        drHaddad().get("/api/v1/patients/" + lina).expect(200);
        ApiClient admin = admin();

        JsonNode board =
                admin.get("/api/v1/wards/" + h.med + "/beds").expect(200).json();
        JsonNode occupied = null;
        for (JsonNode bed : board) {
            if (bed.get("occupied").asBoolean()) {
                occupied = bed;
            }
        }
        assertThat(occupied).isNotNull();
        assertThat(occupied.get("patientName").isNull()).isTrue();
        assertThat(occupied.get("hospitalNumber").isNull()).isTrue();
        assertThat(board.toString()).doesNotContain("Lina");

        JsonNode audit = admin.get("/api/v1/audit?size=100").expect(200).json();
        assertThat(audit.toString()).doesNotContain("Lina", lina.value().toString());
        boolean sawRedactedView = false;
        for (JsonNode entry : audit.get("items")) {
            if (entry.get("action").asString().equals("PATIENT_RECORD_VIEWED")) {
                assertThat(entry.get("redacted").asBoolean()).isTrue();
                assertThat(entry.get("subjectId").isNull()).isTrue();
                sawRedactedView = true;
            }
        }
        assertThat(sawRedactedView)
                .as("the view is listed, without saying whose record")
                .isTrue();

        // The care team does see who is in the bed.
        assertThat(nurseMed()
                        .get("/api/v1/wards/" + h.med + "/beds")
                        .expect(200)
                        .body())
                .contains("Lina");
    }

    private AdmissionId admitToSurg(PatientId patient) {
        return h.admissions.admit(
                h.drNasser,
                IdempotencyKey.random(),
                new AdmitPatient(
                        patient,
                        h.surg,
                        h.surgBeds.get(0),
                        h.drNasser,
                        "Appendicitis",
                        h.today().plusDays(3)));
    }

    private static Map<String, Object> patient(String given, String family) {
        return Map.of("givenName", given, "familyName", family, "dateOfBirth", "1988-07-21", "sex", "FEMALE");
    }
}
