package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Every API operation against every kind of user, through HTTP. The scenario: Lina is admitted to MED under Dr Haddad
 * (who works on MED) with a pending blood test. The five users are:
 *
 * <ul>
 *   <li>ADMIN: the administrator
 *   <li>ATTENDING: Dr Haddad, attending and on MED
 *   <li>OTHER_DOCTOR: Dr Nasser, a doctor with no ward and no relation to Lina
 *   <li>WARD_NURSE: nurse on MED, where Lina is
 *   <li>OTHER_NURSE: nurse on SURG
 * </ul>
 *
 * "Allowed" means the request got past authorization (a 2xx, or a 409 because an earlier allowed user already changed
 * the state). "Denied" means 403 {@code ACCESS_DENIED}, with nothing changed and the refusal audited. Denied users go
 * first so they always see the original state.
 */
class AuthorizationMatrixApiTest extends ApiTest {

    enum User {
        ADMIN,
        ATTENDING,
        OTHER_DOCTOR,
        WARD_NURSE,
        OTHER_NURSE
    }

    static final Set<User> EVERYONE = EnumSet.allOf(User.class);
    static final Set<User> CLINICIANS = EnumSet.complementOf(EnumSet.of(User.ADMIN));
    static final Set<User> ADMIN_ONLY = EnumSet.of(User.ADMIN);
    static final Set<User> CARE_TEAM = EnumSet.of(User.ATTENDING, User.WARD_NURSE);
    static final Set<User> ATTENDING_ONLY = EnumSet.of(User.ATTENDING);

    record Scenario(Hospital h, PatientId lina, AdmissionId admission, ProcedureOrderId order) {
        long admissionVersion() {
            return h.admission(admission).version();
        }

        long orderVersion() {
            return h.order(order).version();
        }

        long patientVersion() {
            return h.read(() -> h.patientRepo.findById(lina).orElseThrow()).version();
        }
    }

    record Operation(String name, Set<User> allowed, BiFunction<ApiClient, Scenario, ApiClient.Response> call) {
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Arguments> operations() {
        return Stream.of(
                        op("search patients", CLINICIANS, (c, s) -> c.get("/api/v1/patients?q=lina")),
                        op("register patient", CLINICIANS, (c, s) -> c.postOnce("/api/v1/patients", newPatient())),
                        op(
                                "read a patient's demographic summary",
                                CLINICIANS,
                                (c, s) -> c.get("/api/v1/patients/" + s.lina() + "/summary")),
                        op("read patient record", CARE_TEAM, (c, s) -> c.get("/api/v1/patients/" + s.lina())),
                        op(
                                "correct patient details",
                                CARE_TEAM,
                                (c, s) -> c.put(
                                        "/api/v1/patients/" + s.lina(),
                                        Map.of(
                                                "expectedVersion", s.patientVersion(),
                                                "givenName", "Lina",
                                                "familyName", "Haddad",
                                                "dateOfBirth", "1980-05-17",
                                                "sex", "FEMALE",
                                                "phone", "+962 7 9123 4567"))),
                        op(
                                "admit",
                                EnumSet.of(User.ATTENDING, User.OTHER_DOCTOR),
                                (c, s) -> c.postOnce(
                                        "/api/v1/admissions",
                                        Map.of(
                                                "patientId",
                                                s.h().registerPatient("New", "Patient" + c.hashCode())
                                                        .value(),
                                                "wardId",
                                                s.h().med.value(),
                                                "attendingDoctorId",
                                                s.h().drHaddad.value(),
                                                "reason",
                                                "Observation",
                                                "expectedDischargeDate",
                                                s.h().today().plusDays(2).toString()))),
                        op("list my patients", CLINICIANS, (c, s) -> c.get("/api/v1/admissions")),
                        op("admission details", CARE_TEAM, (c, s) -> c.get("/api/v1/admissions/" + s.admission())),
                        op(
                                "transfer",
                                CARE_TEAM,
                                (c, s) -> c.postOnce(
                                        "/api/v1/admissions/" + s.admission() + "/transfer",
                                        Map.of(
                                                "expectedVersion",
                                                s.admissionVersion(),
                                                "wardId",
                                                s.h().med.value(),
                                                "reason",
                                                "Closer to the nurses' station"))),
                        op(
                                "change expected discharge",
                                ATTENDING_ONLY,
                                (c, s) -> c.put(
                                        "/api/v1/admissions/" + s.admission() + "/expected-discharge",
                                        Map.of(
                                                "expectedVersion",
                                                s.admissionVersion(),
                                                "date",
                                                s.h().today().plusDays(9).toString()))),
                        op(
                                "change attending doctor",
                                ATTENDING_ONLY,
                                (c, s) -> c.put(
                                        "/api/v1/admissions/" + s.admission() + "/attending-doctor",
                                        Map.of(
                                                "expectedVersion",
                                                s.admissionVersion(),
                                                "doctorId",
                                                s.h().drNasser.value()))),
                        op(
                                "discharge",
                                ATTENDING_ONLY,
                                (c, s) -> c.postOnce(
                                        "/api/v1/admissions/" + s.admission() + "/discharge",
                                        Map.of(
                                                "expectedVersion",
                                                s.admissionVersion(),
                                                "disposition",
                                                "HOME",
                                                "cancelPendingProcedures",
                                                true))),
                        op(
                                "order procedure",
                                ATTENDING_ONLY,
                                (c, s) -> c.postOnce(
                                        "/api/v1/admissions/" + s.admission() + "/procedure-orders",
                                        Map.of("code", "XRAY-CHEST", "priority", "URGENT"))),
                        op(
                                "complete procedure",
                                CARE_TEAM,
                                (c, s) -> c.postOnce(
                                        "/api/v1/procedure-orders/" + s.order() + "/complete",
                                        Map.of("expectedVersion", s.orderVersion(), "outcomeNote", "Sample taken"))),
                        op(
                                "cancel procedure",
                                ATTENDING_ONLY,
                                (c, s) -> c.postOnce(
                                        "/api/v1/procedure-orders/" + s.order() + "/cancel",
                                        Map.of("expectedVersion", s.orderVersion(), "reason", "No longer needed"))),
                        op("worklist", CLINICIANS, (c, s) -> c.get("/api/v1/worklist")),
                        op("procedure catalogue", EVERYONE, (c, s) -> c.get("/api/v1/procedure-types")),
                        op(
                                "define procedure type",
                                ADMIN_ONLY,
                                (c, s) -> c.post(
                                        "/api/v1/procedure-types", Map.of("code", "ECG-12", "name", "12-lead ECG"))),
                        op(
                                "retire procedure type",
                                ADMIN_ONLY,
                                (c, s) -> c.post("/api/v1/procedure-types/OBS-4H/retire", null)),
                        op("ward occupancy", EVERYONE, (c, s) -> c.get("/api/v1/wards")),
                        op("bed board", EVERYONE, (c, s) -> c.get("/api/v1/wards/" + s.h().med + "/beds")),
                        op("ward rooms", EVERYONE, (c, s) -> c.get("/api/v1/wards/" + s.h().med + "/rooms")),
                        op(
                                "create ward",
                                ADMIN_ONLY,
                                (c, s) -> c.post("/api/v1/wards", Map.of("code", "ICU", "name", "Intensive Care"))),
                        op(
                                "add room",
                                ADMIN_ONLY,
                                (c, s) -> c.post("/api/v1/wards/" + s.h().med + "/rooms", Map.of("name", "Room 9"))),
                        op(
                                "add bed",
                                ADMIN_ONLY,
                                (c, s) -> c.post(
                                        "/api/v1/rooms/"
                                                + s.h().read(() ->
                                                                s.h().wardRepo.roomsInWard(s.h().med))
                                                        .getFirst()
                                                        .id()
                                                + "/beds",
                                        Map.of("label", "M-99"))),
                        op(
                                "take a free bed out of service",
                                EnumSet.of(User.ADMIN, User.WARD_NURSE),
                                (c, s) -> c.post(
                                        "/api/v1/beds/" + s.h().medBeds.get(3) + "/out-of-service",
                                        Map.of(
                                                "expectedVersion",
                                                s.h().bed(s.h().medBeds.get(3)).version(),
                                                "reason",
                                                "Broken rail"))),
                        op("list staff", ADMIN_ONLY, (c, s) -> c.get("/api/v1/staff")),
                        op(
                                "create staff",
                                ADMIN_ONLY,
                                (c, s) -> c.post(
                                        "/api/v1/staff",
                                        Map.of(
                                                "username", "new.nurse",
                                                "displayName", "New Nurse",
                                                "role", "NURSE",
                                                "initialPassword", "Initial-Password-1"))),
                        op(
                                "assign staff to a ward",
                                ADMIN_ONLY,
                                (c, s) -> c.post(
                                        "/api/v1/staff/" + s.h().drNasser + "/ward-assignments",
                                        Map.of(
                                                "expectedVersion",
                                                s.h().staff(s.h().drNasser).version(),
                                                "wardId",
                                                s.h().surg.value()))),
                        op(
                                "reset a password",
                                ADMIN_ONLY,
                                (c, s) -> c.post(
                                        "/api/v1/staff/" + s.h().nurseSurg + "/password-reset",
                                        Map.of("temporaryPassword", "Temporary-Pass-77"))),
                        op("list active doctors", EVERYONE, (c, s) -> c.get("/api/v1/doctors")),
                        op(
                                "run a report",
                                EnumSet.of(User.ADMIN, User.ATTENDING, User.OTHER_DOCTOR),
                                (c, s) -> c.get("/api/v1/reports/occupancy")),
                        op("read the audit trail", ADMIN_ONLY, (c, s) -> c.get("/api/v1/audit")))
                .map(Arguments::of);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("operations")
    void onlyTheRightPeopleGetThrough(Operation operation) {
        PatientId lina = h.registerPatient("Lina", "Haddad");
        AdmissionId admission = h.admitToMed(lina, 0);
        ProcedureOrderId order = h.procedures.order(
                h.drHaddad,
                IdempotencyKey.random(),
                new OrderProcedure(admission, "BLOOD-CBC", Priority.ROUTINE, null, null));
        Scenario scenario = new Scenario(h, lina, admission, order);
        Map<User, ApiClient> users = new LinkedHashMap<>();
        // Sign everyone in before anything changes (a password reset in one scenario ends that user's sessions).
        users.put(User.ADMIN, admin());
        users.put(User.ATTENDING, drHaddad());
        users.put(User.OTHER_DOCTOR, drNasser());
        users.put(User.WARD_NURSE, nurseMed());
        users.put(User.OTHER_NURSE, nurseSurg());

        Stream<User> deniedFirst = Stream.concat(
                EVERYONE.stream().filter(u -> !operation.allowed().contains(u)), operation.allowed().stream());
        deniedFirst.forEach(user -> {
            long deniedBefore = h.audit(AuditAction.ACCESS_DENIED).size();
            ApiClient.Response response = operation.call().apply(users.get(user), scenario);
            if (operation.allowed().contains(user)) {
                assertThat(response.status())
                        .as("%s by %s: %s", operation, user, response.body())
                        .isIn(200, 201, 204, 409);
            } else {
                assertThat(response.status())
                        .as("%s by %s: %s", operation, user, response.body())
                        .isEqualTo(403);
                assertThat(response.code()).isEqualTo("ACCESS_DENIED");
                assertThat(h.audit(AuditAction.ACCESS_DENIED))
                        .as("the refusal is audited")
                        .hasSize((int) deniedBefore + 1);
            }
        });
    }

    private static Operation op(
            String name, Set<User> allowed, BiFunction<ApiClient, Scenario, ApiClient.Response> call) {
        return new Operation(name, allowed, call);
    }

    private static Map<String, Object> newPatient() {
        return Map.of(
                "givenName",
                "Sami",
                "familyName",
                "Khoury" + System.nanoTime() % 100000,
                "dateOfBirth",
                "1975-03-04",
                "sex",
                "MALE",
                "confirmedNotDuplicate",
                true);
    }
}
