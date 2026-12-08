package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * A stay from registration to discharge through the HTTP API, and the rules and guarantees on the way: duplicates,
 * occupied beds, stale versions, safe retries, and many clients at once. The service tests cover the same rules in
 * depth; these show they hold end to end, with JSON, sessions and the real connection pool in between.
 */
class ClinicalWorkflowApiTest extends ApiTest {

    @Test
    void aStayFromRegistrationToDischarge() {
        ApiClient nurse = nurseMed();
        ApiClient doctor = drHaddad();

        ApiClient.Response registered = nurse.postOnce("/api/v1/patients", patient("Maha", "Qasem", "1959-11-30"))
                .expect(201);
        UUID patient = registered.id();
        assertThat(registered.header("Location")).isEqualTo("/api/v1/patients/" + patient);
        assertThat(registered.json().get("hospitalNumber").asString()).startsWith("WA-");

        ApiClient.Response admitted = doctor.postOnce("/api/v1/admissions", admit(patient, h.med.value(), null))
                .expect(201);
        UUID admission = admitted.id();
        assertThat(admitted.header("Location")).isEqualTo("/api/v1/admissions/" + admission);
        JsonNode onWard = nurse.get("/api/v1/admissions").expect(200).json();
        assertThat(onWard).hasSize(1);
        assertThat(onWard.get(0).get("id").asString()).isEqualTo(admission.toString());
        assertThat(onWard.get(0).get("attendingDoctorId").asString())
                .isEqualTo(h.drHaddad.value().toString());
        assertThat(ward(nurse, h.med.value()).get("occupied").asInt()).isEqualTo(1);

        UUID order = doctor.postOnce(
                        "/api/v1/admissions/" + admission + "/procedure-orders",
                        Map.of("code", "BLOOD-CBC", "priority", "URGENT", "instructions", "Fasting sample"))
                .expect(201)
                .id();
        JsonNode worklist = nurse.get("/api/v1/worklist").expect(200).json();
        assertThat(worklist).hasSize(1);
        assertThat(worklist.get(0).get("orderId").asString()).isEqualTo(order.toString());
        assertThat(worklist.get(0).get("patientName").asString()).isEqualTo("Maha Qasem");
        nurse.postOnce(
                        "/api/v1/procedure-orders/" + order + "/complete",
                        Map.of(
                                "expectedVersion",
                                worklist.get(0).get("version").asLong(),
                                "outcomeNote",
                                "Sent to lab"))
                .expect(204);
        assertThat(nurse.get("/api/v1/worklist").expect(200).json()).isEmpty();

        // Move to SURG: the SURG nurse now sees the patient and the MED nurse no longer does.
        doctor.postOnce(
                        "/api/v1/admissions/" + admission + "/transfer",
                        Map.of(
                                "expectedVersion",
                                version(doctor, admission),
                                "wardId",
                                h.surg.value(),
                                "reason",
                                "Surgical review"))
                .expect(204);
        assertThat(nurseSurg().get("/api/v1/admissions/" + admission).status()).isEqualTo(200);
        assertThat(nurse.get("/api/v1/admissions/" + admission).status()).isEqualTo(403);
        assertThat(ward(doctor, h.med.value()).get("occupied").asInt()).isZero();
        assertThat(ward(doctor, h.surg.value()).get("occupied").asInt()).isEqualTo(1);

        UUID pending = doctor.postOnce(
                        "/api/v1/admissions/" + admission + "/procedure-orders",
                        Map.of("code", "XRAY-CHEST", "priority", "ROUTINE"))
                .expect(201)
                .id();
        Map<String, Object> discharge = new HashMap<>(
                Map.of("expectedVersion", version(doctor, admission), "disposition", "HOME", "note", "Well on review"));
        assertThat(doctor.postOnce("/api/v1/admissions/" + admission + "/discharge", discharge)
                        .code())
                .isEqualTo("PENDING_PROCEDURES");
        discharge.put("cancelPendingProcedures", true);
        doctor.postOnce("/api/v1/admissions/" + admission + "/discharge", discharge)
                .expect(204);

        JsonNode details =
                doctor.get("/api/v1/admissions/" + admission).expect(200).json();
        assertThat(details.at("/admission/status").asString()).isEqualTo("DISCHARGED");
        assertThat(details.at("/admission/stays")).hasSize(2);
        assertThat(details.get("procedures").toString()).contains(pending.toString(), "CANCELLED", "COMPLETED");
        assertThat(ward(doctor, h.surg.value()).get("occupied").asInt()).isZero();
        assertThat(h.audit(AuditAction.PATIENT_DISCHARGED)).hasSize(1);
    }

    @Test
    void theRulesSurfaceAsProblemsTheClientCanActOn() {
        ApiClient nurse = nurseMed();
        ApiClient doctor = drHaddad();
        PatientId lina = h.registerPatient("Lina", "Haddad");
        AdmissionId linaStay = h.admitToMed(lina, 0);

        // Same name and birth date: the client must confirm it is a different person.
        ApiClient.Response duplicate = nurse.postOnce("/api/v1/patients", patient("Lina", "Haddad", "1980-05-17"));
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.code()).isEqualTo("POSSIBLE_DUPLICATE_PATIENT");
        Map<String, Object> confirmed = new HashMap<>(patient("Lina", "Haddad", "1980-05-17"));
        confirmed.put("confirmedNotDuplicate", true);
        UUID otherLina =
                nurse.postOnce("/api/v1/patients", confirmed).expect(201).id();

        assertThat(doctor.postOnce("/api/v1/admissions", admit(lina.value(), h.med.value(), null))
                        .code())
                .isEqualTo("PATIENT_ALREADY_ADMITTED");
        assertThat(doctor.postOnce(
                                "/api/v1/admissions",
                                admit(otherLina, h.med.value(), h.medBeds.get(0).value()))
                        .code())
                .isEqualTo("BED_OCCUPIED");

        long version = h.admission(linaStay).version();
        doctor.put(
                        "/api/v1/admissions/" + linaStay + "/expected-discharge",
                        Map.of(
                                "expectedVersion",
                                version,
                                "date",
                                h.today().plusDays(8).toString()))
                .expect(204);
        ApiClient.Response stale = nurse.postOnce(
                "/api/v1/admissions/" + linaStay + "/transfer",
                Map.of("expectedVersion", version, "wardId", h.med.value()));
        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.code()).isEqualTo("STALE_VERSION");

        ApiClient.Response invalid = doctor.postOnce("/api/v1/admissions", Map.of("reason", "x".repeat(1001)));
        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.json().get("errors").toString())
                .contains("patientId", "wardId", "attendingDoctorId", "expectedDischargeDate", "reason");
        assertThat(doctor.postOnce(
                                "/api/v1/admissions/" + linaStay + "/procedure-orders",
                                Map.of("code", "BLOOD-CBC", "priority", "WHENEVER"))
                        .code())
                .isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void aRetriedRequestIsAnsweredOnceAndActsOnce() {
        ApiClient doctor = drHaddad();
        PatientId patient = h.registerPatient("Yara", "Amin");
        String key = UUID.randomUUID().toString();
        Map<String, Object> body = admit(patient.value(), h.med.value(), null);

        UUID first = doctor.post("/api/v1/admissions", body, "Idempotency-Key", key)
                .expect(201)
                .id();
        UUID second = doctor.post("/api/v1/admissions", body, "Idempotency-Key", key)
                .expect(201)
                .id();
        assertThat(second).isEqualTo(first);
        assertThat(h.audit(AuditAction.PATIENT_ADMITTED)).hasSize(1);

        String transferKey = UUID.randomUUID().toString();
        Map<String, Object> transfer =
                Map.of("expectedVersion", version(doctor, first), "wardId", h.surg.value(), "reason", "Theatre");
        doctor.post("/api/v1/admissions/" + first + "/transfer", transfer, "Idempotency-Key", transferKey)
                .expect(204);
        // The retry carries the version the client read before the first attempt; it is answered, not refused.
        doctor.post("/api/v1/admissions/" + first + "/transfer", transfer, "Idempotency-Key", transferKey)
                .expect(204);
        assertThat(h.audit(AuditAction.PATIENT_TRANSFERRED)).hasSize(1);
        assertThat(h.admission(new AdmissionId(first)).stays()).hasSize(2);
    }

    @Test
    void manyDoctorsAdmittingAtOnceNeverShareABed() throws Exception {
        int patients = 10; // for 6 beds (4 on MED, 2 on SURG)
        List<UUID> waiting = new ArrayList<>();
        for (int i = 0; i < patients; i++) {
            waiting.add(h.registerPatient("Rush", "Patient" + i).value());
        }
        List<ApiClient> doctors = new ArrayList<>();
        for (int i = 0; i < patients; i++) {
            doctors.add(i % 2 == 0 ? drHaddad() : drNasser());
        }

        CountDownLatch start = new CountDownLatch(1);
        List<Future<ApiClient.Response>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(patients)) {
            for (int i = 0; i < patients; i++) {
                ApiClient doctor = doctors.get(i);
                UUID patient = waiting.get(i);
                UUID ward = (i % 3 == 0 ? h.surg : h.med).value();
                Callable<ApiClient.Response> admit = () -> {
                    start.await();
                    return doctor.postOnce("/api/v1/admissions", admit(patient, ward, null));
                };
                results.add(pool.submit(admit));
            }
            start.countDown();
        }

        int admitted = 0;
        int busy = 0;
        for (Future<ApiClient.Response> result : results) {
            ApiClient.Response r = result.get();
            if (r.status() == 201) {
                admitted++;
            } else {
                assertThat(r.status()).as(r.body()).isEqualTo(409);
                assertThat(r.code()).isIn("NO_FREE_BED", "BUSY");
                busy += r.code().equals("BUSY") ? 1 : 0;
            }
        }
        assertThat(h.occupiedBeds()).hasSize(admitted);
        assertThat(h.audit(AuditAction.PATIENT_ADMITTED)).hasSize(admitted);
        // MED gets 6 requests for 4 beds and SURG 4 for 2, so both wards fill unless a request was told BUSY.
        assertThat(admitted).isLessThanOrEqualTo(6);
        if (busy == 0) {
            assertThat(admitted).isEqualTo(6);
        }
    }

    private static long version(ApiClient client, UUID admission) {
        return client.get("/api/v1/admissions/" + admission)
                .expect(200)
                .json()
                .at("/admission/version")
                .asLong();
    }

    private static JsonNode ward(ApiClient client, UUID ward) {
        for (JsonNode w : client.get("/api/v1/wards").expect(200).json()) {
            if (w.get("id").asString().equals(ward.toString())) {
                return w;
            }
        }
        throw new AssertionError("no ward " + ward);
    }

    private Map<String, Object> admit(UUID patient, UUID ward, UUID bed) {
        Map<String, Object> body = new HashMap<>(Map.of(
                "patientId",
                patient,
                "wardId",
                ward,
                "attendingDoctorId",
                h.drHaddad.value(),
                "reason",
                "Chest pain under observation",
                "expectedDischargeDate",
                h.today().plusDays(3).toString()));
        if (bed != null) {
            body.put("bedId", bed);
        }
        return body;
    }

    private static Map<String, Object> patient(String given, String family, String born) {
        return Map.of("givenName", given, "familyName", family, "dateOfBirth", born, "sex", "FEMALE");
    }
}
