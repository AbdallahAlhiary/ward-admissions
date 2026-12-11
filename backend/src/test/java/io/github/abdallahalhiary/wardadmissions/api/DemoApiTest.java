package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.demo.application.DemoService;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.TestDatabase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** The demo profile end to end: what a visitor finds after a reset, what they cannot break, and the reset itself. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
class DemoApiTest {

    private static final String PASSWORD = "visit the ward demo";
    private static final AtomicInteger ADDRESSES = new AtomicInteger(10);

    @LocalServerPort
    int port;

    @Autowired
    DemoService demo;

    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.get().demoSpringProperties().forEach((key, value) -> registry.add(key, () -> value));
        registry.add("ward-admissions.housekeeping.enabled", () -> "false");
        registry.add("ward-admissions.demo.password", () -> PASSWORD);
        registry.add("ward-admissions.demo.reset-cron", () -> "-");
        registry.add("ward-admissions.demo.writes-per-minute", () -> "12");
    }

    @BeforeEach
    void freshDemo() {
        demo.resetOnSchedule();
    }

    @Test
    void aResetLeavesAFictionalHospitalWithTwoWeeksOfHistory() {
        ApiClient nurse = signIn("demo.nurse");
        ApiClient doctor = signIn("demo.doctor");

        assertThat(nurse.get("/api/v1/admissions").expect(200).json()).isNotEmpty();
        assertThat(doctor.get("/api/v1/worklist").expect(200).json()).isNotEmpty();
        JsonNode days = doctor.get("/api/v1/reports/admissions?from="
                        + java.time.LocalDate.now().minusDays(14))
                .expect(200)
                .json()
                .get("rows");
        int admissions = 0;
        int discharges = 0;
        for (JsonNode day : days) {
            admissions += day.get("admissions").asInt();
            discharges += day.get("discharges").asInt();
        }
        assertThat(admissions).isGreaterThan(15);
        assertThat(discharges).isGreaterThan(5);
        assertThat(count("select count(*) from patient p where not exists "
                        + "(select 1 from admission a where a.patient_id = p.id)"))
                .as("some patients are waiting to be admitted")
                .isPositive();
        assertThat(count("select count(*) from procedure_order where status = 'PENDING' and due_at < now()"))
                .as("something is overdue")
                .isPositive();
        // Nothing that looks like a real identifier: no phone numbers at all, invented names only.
        assertThat(count("select count(*) from patient where phone is not null"))
                .isZero();
        assertThat(count("select count(*) from audit_event where action = 'DEMO_RESET'"))
                .isEqualTo(1);
    }

    @Test
    void theSignInPageCanListTheAccountsButNeverThePassword() {
        ApiClient visitor = new ApiClient(port).from(nextAddress());
        ApiClient.Response response = visitor.get("/api/v1/demo").expect(200);

        assertThat(response.json().get("accounts").toString()).contains("demo.admin", "demo.doctor", "demo.nurse");
        assertThat(response.body()).doesNotContain(PASSWORD);
    }

    @Test
    void theAuditTrailDoesNotShowVisitorsEachOthersAddresses() {
        String address = nextAddress();
        signIn("demo.admin", address);
        ApiClient admin = signIn("demo.admin");

        assertThat(count("select count(*) from audit_event where details::text like '%clientAddress%'"))
                .as("recorded, but not shown")
                .isPositive();
        assertThat(admin.get("/api/v1/audit?action=LOGIN_SUCCEEDED").expect(200).body())
                .contains("LOGIN_SUCCEEDED")
                .doesNotContain("clientAddress", address);
    }

    @Test
    void visitorsCannotLockEachOtherOut() {
        ApiClient admin = signIn("demo.admin");
        ApiClient nurse = signIn("demo.nurse");
        UUID nurseId =
                UUID.fromString(nurse.get("/api/v1/auth/me").json().get("id").asString());
        long version = -1;
        for (JsonNode member : admin.get("/api/v1/staff").expect(200).json()) {
            if (member.get("id").asString().equals(nurseId.toString())) {
                version = member.get("version").asLong();
            }
        }

        assertThat(admin.post(
                                "/api/v1/staff/" + nurseId + "/password-reset",
                                Map.of("temporaryPassword", "Temporary-Pass-77"))
                        .code())
                .isEqualTo("ACCOUNT_MANAGED_BY_ENVIRONMENT");
        assertThat(admin.post("/api/v1/staff/" + nurseId + "/deactivate", Map.of("expectedVersion", version))
                        .code())
                .isEqualTo("ACCOUNT_MANAGED_BY_ENVIRONMENT");
        assertThat(nurse.post(
                                "/api/v1/auth/password",
                                Map.of("currentPassword", PASSWORD, "newPassword", "a brand new secret"))
                        .code())
                .isEqualTo("ACCOUNT_MANAGED_BY_ENVIRONMENT");
        signIn("demo.nurse"); // still works for the next visitor
    }

    @Test
    void theAdministratorCanResetButNotRepeatedlyAndOthersCannot() {
        ApiClient nurse = signIn("demo.nurse");
        assertThat(nurse.post("/api/v1/demo/reset", null).status()).isEqualTo(403);

        long patientsBefore = count("select count(*) from patient");
        ApiClient admin = signIn("demo.admin");
        // The reset just before this test counts: the button is refused until the interval has passed.
        assertThat(admin.post("/api/v1/demo/reset", null).code()).isEqualTo("DEMO_RESET_TOO_SOON");

        demo.resetOnSchedule();
        assertThat(count("select count(*) from patient")).isEqualTo(patientsBefore);
        assertThat(admin.get("/api/v1/auth/me").status())
                .as("a reset recreates the accounts, so every session ends")
                .isEqualTo(401);
    }

    @Test
    void oneAddressCannotFloodTheDemoWithChanges() {
        String address = nextAddress();
        ApiClient nurse = signIn("demo.nurse", address);
        List<Integer> statuses = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            statuses.add(nurse.postOnce(
                            "/api/v1/patients",
                            Map.of(
                                    "givenName",
                                    "Flood",
                                    "familyName",
                                    "Test" + i,
                                    "dateOfBirth",
                                    "1990-01-01",
                                    "sex",
                                    "UNKNOWN"))
                    .status());
        }
        // Signing in used one of the twelve writes allowed per minute.
        assertThat(statuses.subList(0, 11)).containsOnly(201);
        ApiClient.Response refused = nurse.postOnce("/api/v1/patients", Map.of());
        assertThat(statuses.get(11)).isEqualTo(429);
        assertThat(refused.code()).isEqualTo("DEMO_RATE_LIMITED");
        assertThat(refused.header("Retry-After")).isNotNull();
        // Reading is not limited, and another address is not affected.
        assertThat(nurse.get("/api/v1/admissions").status()).isEqualTo(200);
        signIn("demo.doctor", nextAddress());
        // Signing out still works, so nobody is left signed in without knowing it.
        nurse.postOnce("/api/v1/auth/logout", Map.of()).expect(204);
        nurse.get("/api/v1/auth/me").expect(401);
    }

    @Test
    void aRestartKeepsRecentDemoDataAndRemembersTheLastReset() {
        ApiClient nurse = signIn("demo.nurse");
        nurse.postOnce(
                        "/api/v1/patients",
                        Map.of(
                                "givenName",
                                "Visitor",
                                "familyName",
                                "Entry",
                                "dateOfBirth",
                                "1990-01-01",
                                "sex",
                                "UNKNOWN"))
                .expect(201);
        long patients = count("select count(*) from patient");

        demo.prepareAtStartup(); // as on a restart a few minutes after the last reset

        assertThat(count("select count(*) from patient")).isEqualTo(patients);
        assertThat(count("select count(*) from audit_event where action = 'DEMO_RESET'"))
                .isEqualTo(1);
        assertThat(demo.status().lastReset()).isNotNull();
    }

    private ApiClient signIn(String username) {
        return signIn(username, nextAddress());
    }

    private ApiClient signIn(String username, String address) {
        ApiClient client = new ApiClient(port).from(address);
        client.login(username, PASSWORD).expect(200);
        return client;
    }

    private static String nextAddress() {
        return "198.51.100." + ADDRESSES.incrementAndGet();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }
}
