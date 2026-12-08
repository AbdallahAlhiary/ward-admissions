package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import io.github.abdallahalhiary.wardadmissions.support.MutableClock;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import tools.jackson.databind.JsonNode;

/**
 * Every report computed from a small history whose right answers can be worked out by hand, then fetched in each
 * format. The history, in hospital time (D = today):
 *
 * <ul>
 *   <li>D-2 09:00 Asma admitted to MED; D-1 09:00 discharged home: one stay of exactly one day.
 *   <li>D-2 10:00 Bilal admitted to SURG and still there.
 *   <li>D-2 11:00 blood count ordered for Bilal, due 11:20; done at 11:30: 30 minutes, after the due time.
 *   <li>D-1 11:00 STAT chest X-ray ordered for Bilal, due 12:00; still pending, so overdue.
 *   <li>Now: Cyrus admitted to MED, and one MED bed out of service.
 * </ul>
 */
class ReportsApiTest extends ApiTest {

    private static final ZoneId ZONE = MutableClock.HOSPITAL_ZONE;
    private LocalDate today;
    private Instant bilalAdmitted;

    @BeforeEach
    void history() {
        today = LocalDate.now(ZONE);
        LocalDate d2 = today.minusDays(2);
        LocalDate d1 = today.minusDays(1);
        at(d2, "08:00");
        PatientId asma = h.registerPatient("Asma", "Rahal");
        PatientId bilal = h.registerPatient("Bilal", "Tamimi");
        PatientId cyrus = h.registerPatient("Cyrus", "Haddad");

        at(d2, "09:00");
        AdmissionId asmaStay = h.admitToMed(asma, 0);
        bilalAdmitted = at(d2, "10:00");
        AdmissionId bilalStay = h.admissions.admit(
                h.drNasser,
                IdempotencyKey.random(),
                new AdmitPatient(bilal, h.surg, h.surgBeds.get(0), h.drNasser, "Appendicitis", today.plusDays(1)));
        at(d2, "11:00");
        ProcedureOrderId bloods = h.procedures.order(
                h.drNasser,
                IdempotencyKey.random(),
                new OrderProcedure(bilalStay, "BLOOD-CBC", Priority.ROUTINE, time(d2, "11:20"), null));
        at(d2, "11:30");
        h.procedures.complete(
                h.nurseSurg, IdempotencyKey.random(), bloods, h.order(bloods).version(), "Sent to lab");

        at(d1, "09:00");
        h.admissions.discharge(
                h.drHaddad,
                IdempotencyKey.random(),
                new DischargePatient(
                        asmaStay, h.admission(asmaStay).version(), DischargeDisposition.HOME, null, false));
        at(d1, "11:00");
        h.procedures.order(
                h.drNasser,
                IdempotencyKey.random(),
                new OrderProcedure(bilalStay, "XRAY-CHEST", Priority.STAT, time(d1, "12:00"), null));

        h.clock.set(Instant.now().minusSeconds(1));
        h.admitToMed(cyrus, 1);
        h.wards.takeBedOutOfService(
                h.admin, h.medBeds.get(3), h.bed(h.medBeds.get(3)).version(), "Broken rail");
    }

    @Test
    void figuresMatchTheHistory() {
        ApiClient admin = admin();
        String period = "?from=" + today.minusDays(2) + "&to=" + today;

        JsonNode occupancy = rows(admin.get("/api/v1/reports/occupancy"));
        assertThat(row(occupancy, "ward", "MED").toString())
                .isEqualTo("{\"ward\":\"MED\",\"wardName\":\"General Medicine\",\"beds\":4,\"occupied\":1,"
                        + "\"outOfService\":1,\"available\":2,\"occupancyPercent\":33.3}");
        assertThat(row(occupancy, "ward", "SURG").get("occupancyPercent").asDouble())
                .isEqualTo(50.0);

        JsonNode days = rows(admin.get("/api/v1/reports/admissions" + period));
        assertThat(days).hasSize(3);
        assertThat(counts(days, 0)).isEqualTo("2/0");
        assertThat(counts(days, 1)).isEqualTo("0/1");
        assertThat(counts(days, 2)).isEqualTo("1/0");

        JsonNode stay = rows(admin.get("/api/v1/reports/length-of-stay" + period));
        assertThat(stay).hasSize(2);
        assertThat(row(stay, "ward", "MED").get("averageDays").asDouble()).isEqualTo(1.0);
        assertThat(row(stay, "ward", "All wards").get("discharges").asInt()).isEqualTo(1);

        JsonNode procedures = rows(admin.get("/api/v1/reports/procedures" + period));
        JsonNode cbc = row(procedures, "code", "BLOOD-CBC");
        assertThat(cbc.get("completed").asInt()).isEqualTo(1);
        assertThat(cbc.get("completionPercent").asDouble()).isEqualTo(100.0);
        assertThat(cbc.get("medianTurnaroundMinutes").asDouble()).isEqualTo(30.0);
        assertThat(cbc.get("completedAfterDue").asInt()).isEqualTo(1);
        JsonNode xray = row(procedures, "code", "XRAY-CHEST");
        assertThat(xray.get("pending").asInt()).isEqualTo(1);
        assertThat(xray.get("completionPercent").isNull())
                .as("no closed orders, so no rate rather than a made-up 0%")
                .isTrue();

        JsonNode outstanding = rows(admin.get("/api/v1/reports/outstanding-procedures"));
        assertThat(outstanding).hasSize(1);
        assertThat(outstanding.get(0).get("ward").asString()).isEqualTo("SURG");
        assertThat(outstanding.get(0).get("priority").asString()).isEqualTo("STAT");
        assertThat(outstanding.get(0).get("overdue").asInt()).isEqualTo(1);

        JsonNode use = rows(admin.get("/api/v1/reports/utilization" + period));
        Instant start = today.minusDays(2).atStartOfDay(ZONE).toInstant();
        double daysSoFar = Duration.between(start, Instant.now()).toSeconds() / 86400.0;
        double bilalDays = Duration.between(bilalAdmitted, Instant.now()).toSeconds() / 86400.0;
        JsonNode surg = row(use, "ward", "SURG");
        assertThat(surg.get("bedDaysAvailable").asDouble()).isCloseTo(2 * daysSoFar, within(0.1));
        assertThat(surg.get("bedDaysOccupied").asDouble()).isCloseTo(bilalDays, within(0.1));
        assertThat(surg.get("utilizationPercent").asDouble()).isCloseTo(100 * bilalDays / (2 * daysSoFar), within(0.2));
        assertThat(row(use, "ward", "MED").get("bedDaysOccupied").asDouble()).isCloseTo(1.0, within(0.1));
    }

    @Test
    void downloadsComeInEachFormatWithAFileName() throws Exception {
        ApiClient doctor = drHaddad();

        ApiClient.Response csv = doctor.get("/api/v1/reports/occupancy?format=csv");
        assertThat(csv.status()).isEqualTo(200);
        assertThat(csv.header("Content-Type")).isEqualTo("text/csv;charset=UTF-8");
        assertThat(csv.header("Content-Disposition")).isEqualTo("attachment; filename=\"occupancy_" + today + ".csv\"");
        assertThat(csv.body()).startsWith("Ward,Ward name,Beds,").contains("\r\nMED,");

        ApiClient.Response xml = doctor.get("/api/v1/reports/admissions?format=xml&from=" + today.minusDays(2));
        Document doc = DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.body().getBytes(StandardCharsets.UTF_8)));
        assertThat(doc.getDocumentElement().getAttribute("from"))
                .isEqualTo(today.minusDays(2).toString());
        assertThat(doc.getElementsByTagName("row").getLength()).isEqualTo(3);

        ApiClient.Response text = doctor.get("/api/v1/reports/procedures?format=text");
        assertThat(text.header("Content-Type")).isEqualTo("text/plain;charset=UTF-8");
        assertThat(text.body()).startsWith("Procedures ordered in the period\n").contains("BLOOD-CBC", "Note: ");
    }

    @Test
    void aWardNameTypedAsAFormulaReachesTheSpreadsheetAsText() {
        ApiClient admin = admin();
        admin.post("/api/v1/wards", Map.of("code", "OBS", "name", "=HYPERLINK(\"http://example.invalid\")"))
                .expect(201);

        String csv = admin.get("/api/v1/reports/occupancy?format=csv").body();
        assertThat(csv).contains("OBS,\"'=HYPERLINK(\"\"http://example.invalid\"\")\",0,0,0,0,");
    }

    @Test
    void badRequestsAreRefusedClearly() {
        ApiClient doctor = drHaddad();
        assertThat(doctor.get("/api/v1/reports/revenue").status()).isEqualTo(404);
        assertThat(doctor.get("/api/v1/reports/occupancy?format=pdf").code()).isEqualTo("VALIDATION_FAILED");
        assertThat(doctor.get("/api/v1/reports/admissions?from=" + today + "&to=" + today.minusDays(1))
                        .code())
                .isEqualTo("VALIDATION_FAILED");
        assertThat(doctor.get("/api/v1/reports/admissions?from=" + today.minusYears(2))
                        .code())
                .isEqualTo("VALIDATION_FAILED");
        assertThat(doctor.get("/api/v1/reports/admissions?from=yesterday").code())
                .isEqualTo("VALIDATION_FAILED");
        // Nurses work from the worklist and bed board; reports are for doctors and administrators.
        assertThat(nurseMed().get("/api/v1/reports/occupancy?format=csv").status())
                .isEqualTo(403);
    }

    private Instant at(LocalDate day, String time) {
        Instant instant = time(day, time);
        h.clock.set(instant);
        return instant;
    }

    private static Instant time(LocalDate day, String time) {
        return day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
    }

    private static JsonNode rows(ApiClient.Response response) {
        return response.expect(200).json().get("rows");
    }

    private static JsonNode row(JsonNode rows, String key, String value) {
        for (JsonNode row : rows) {
            if (row.get(key).asString().equals(value)) {
                return row;
            }
        }
        throw new AssertionError("no row with " + key + "=" + value + " in " + rows);
    }

    private static String counts(JsonNode days, int index) {
        JsonNode day = days.get(index);
        return day.get("admissions").asInt() + "/" + day.get("discharges").asInt();
    }
}
