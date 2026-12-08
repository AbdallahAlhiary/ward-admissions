package io.github.abdallahalhiary.wardadmissions.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.PostgresTestcontainer;
import io.github.abdallahalhiary.wardadmissions.WardAdmissionsApplication;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionService;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialStore;
import io.github.abdallahalhiary.wardadmissions.auth.application.PasswordHasher;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientService;
import io.github.abdallahalhiary.wardadmissions.patient.application.RegisterPatient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.StorageUnavailableException;
import io.github.abdallahalhiary.wardadmissions.shared.application.TransactionRunner;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.TestDatabase;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardAdministrationService;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The whole application, started the way production starts it (Spring Boot, Flyway as the schema owner, the pool as
 * the restricted application role), stopped, and started again against the same database.
 */
class RestartAndRecoveryTest {

    static ConfigurableApplicationContext start(Map<String, Object> properties, WebApplicationType type) {
        Map<String, Object> all = new HashMap<>(properties);
        all.put("ward-admissions.housekeeping.enabled", "false");
        all.put("server.port", "0");
        // As command-line arguments, which take precedence over application.yml as they would in a deployment.
        String[] args = all.entrySet().stream()
                .map(e -> "--" + e.getKey() + "=" + e.getValue())
                .toArray(String[]::new);
        return new SpringApplicationBuilder(WardAdmissionsApplication.class)
                .web(type)
                .run(args);
    }

    @Test
    void everythingWrittenBeforeARestartIsThereAfterItAndRetriesStillAnswerTheSame() {
        TestDatabase db = TestDatabase.get();
        db.reset();
        IdempotencyKey admitKey = IdempotencyKey.random();
        AdmitPatient admit;
        AdmissionId admitted;
        StaffId doctor;
        PatientId patient;

        try (ConfigurableApplicationContext first = start(db.springProperties(), WebApplicationType.SERVLET)) {
            assertThat(first.getBean(Clock.class).getZone()).isEqualTo(ZoneId.of("Asia/Amman"));
            StaffMember admin = StaffMember.create("admin", "Site Administrator", Role.ADMIN);
            first.getBean(TransactionRunner.class)
                    .run(() -> first.getBean(StaffRepository.class).insert(admin));
            WardAdministrationService wards = first.getBean(WardAdministrationService.class);
            StaffAdministrationService staff = first.getBean(StaffAdministrationService.class);
            WardId med = wards.createWard(admin.id(), "MED", "General Medicine");
            RoomId room = wards.addRoom(admin.id(), med, "Room 1");
            BedId bed = wards.addBed(admin.id(), room, "M-1");
            doctor = staff.create(admin.id(), "r.haddad", "Dr Rana Haddad", Role.DOCTOR);
            staff.assignToWard(admin.id(), doctor, 0, med);
            patient = first.getBean(PatientService.class)
                    .register(
                            doctor,
                            IdempotencyKey.random(),
                            new RegisterPatient("Lina", "Haddad", LocalDate.of(1980, 5, 17), Sex.FEMALE, null, false));
            admit = new AdmitPatient(patient, med, bed, doctor, "Pneumonia", LocalDate.now(first.getBean(Clock.class)));
            admitted = first.getBean(AdmissionService.class).admit(doctor, admitKey, admit);
        }

        try (ConfigurableApplicationContext second = start(db.springProperties(), WebApplicationType.SERVLET)) {
            TransactionRunner tx = second.getBean(TransactionRunner.class);
            Admission reloaded = tx.inTransaction(
                            () -> second.getBean(AdmissionRepository.class).findById(admitted))
                    .orElseThrow();
            assertThat(reloaded.isActive()).isTrue();
            assertThat(reloaded.patientId()).isEqualTo(patient);

            // A client that never saw the response retries after the restart: same answer, nothing done twice.
            AdmissionId retried = second.getBean(AdmissionService.class).admit(doctor, admitKey, admit);
            assertThat(retried).isEqualTo(admitted);
            List<AuditEvent> trail =
                    tx.inTransaction(() -> second.getBean(AuditLog.class).forPatient(patient));
            assertThat(trail)
                    .extracting(AuditEvent::action)
                    .containsExactly(AuditAction.PATIENT_REGISTERED, AuditAction.PATIENT_ADMITTED);

            // The hospital number sequence continues; it does not restart with the application.
            PatientId next = second.getBean(PatientService.class)
                    .register(
                            doctor,
                            IdempotencyKey.random(),
                            new RegisterPatient("Sami", "Khoury", LocalDate.of(1975, 1, 2), Sex.MALE, null, false));
            String number = tx.inTransaction(
                            () -> second.getBean(PatientRepository.class).findById(next))
                    .orElseThrow()
                    .hospitalNumber()
                    .value();
            assertThat(number).startsWith("WA-0000002-");
        }
    }

    @Test
    void withoutDatabaseCredentialsTheApplicationRefusesToStart() {
        // No defaults in application.yml: a missing secret must fail loudly, not fall back to a known password.
        assertThatThrownBy(() -> start(
                                Map.of("ward-admissions.security.proxy.shared-secret", TestDatabase.PROXY_SECRET),
                                WebApplicationType.SERVLET)
                        .close())
                .hasStackTraceContaining(
                        "Database settings are missing: DATABASE_URL, DATABASE_USERNAME, DATABASE_PASSWORD");
    }

    @Test
    void withoutTheProxySecretTheApplicationRefusesToStart() {
        // Otherwise the API would be open to anyone who finds the Render hostname.
        Map<String, Object> props = new HashMap<>(TestDatabase.get().springProperties());
        props.put("ward-admissions.security.proxy.shared-secret", "");
        assertThatThrownBy(() -> start(props, WebApplicationType.SERVLET).close())
                .hasStackTraceContaining("PROXY_SHARED_SECRET is not set");
        props.put("ward-admissions.security.proxy.shared-secret", "too-short");
        assertThatThrownBy(() -> start(props, WebApplicationType.SERVLET).close())
                .hasStackTraceContaining("at least 32 characters");
    }

    @Test
    void aSecureCookieNameWithoutSecureCookiesRefusesToStart() {
        Map<String, Object> props = new HashMap<>(TestDatabase.get().springProperties());
        props.put("server.servlet.session.cookie.secure", "false");
        assertThatThrownBy(() -> start(props, WebApplicationType.SERVLET).close())
                .hasStackTraceContaining("needs COOKIE_SECURE=true");
    }

    @Test
    void migrationsAreRepeatableOnAnAlreadyMigratedDatabase() {
        TestDatabase db = TestDatabase.get();
        try (ConfigurableApplicationContext app = start(db.springProperties(), WebApplicationType.SERVLET)) {
            assertThat(app.isActive()).isTrue(); // Flyway validated and found nothing to do
            int applied = db.ownerJdbc()
                    .sql("select count(*) from flyway_schema_history where success")
                    .query(Integer.class)
                    .single();
            assertThat(applied).isEqualTo(4);
        }
    }

    /**
     * The database stops answering (the container is paused, which looks like a network partition or a suspended
     * serverless database). Liveness stays UP, so the platform does not restart a healthy process; readiness goes
     * DOWN; use cases fail fast with STORAGE_UNAVAILABLE. When the database comes back, everything recovers without
     * a restart.
     */
    @Test
    void readinessFollowsTheDatabaseWhileLivenessDoesNot() throws Exception {
        try (PostgreSQLContainer postgres = new PostgreSQLContainer(PostgresTestcontainer.IMAGE)) {
            postgres.start();
            Map<String, Object> props = new HashMap<>();
            props.put("spring.datasource.url", postgres.getJdbcUrl());
            props.put("spring.datasource.username", postgres.getUsername());
            props.put("spring.datasource.password", postgres.getPassword());
            props.put("spring.datasource.hikari.connection-timeout", "2000");
            props.put("spring.datasource.hikari.validation-timeout", "1000");
            props.put("spring.datasource.hikari.data-source-properties.connectTimeout", "2");
            props.put("spring.datasource.hikari.data-source-properties.socketTimeout", "3");
            props.put("spring.datasource.hikari.data-source-properties.loginTimeout", "2");
            props.put("ward-admissions.security.proxy.shared-secret", TestDatabase.PROXY_SECRET);
            try (ConfigurableApplicationContext app = start(props, WebApplicationType.SERVLET)) {
                int port = Integer.parseInt(app.getEnvironment().getProperty("local.server.port"));
                PatientService patients = app.getBean(PatientService.class);
                StaffId nobody = StaffId.random();

                assertThat(status(port, "/actuator/health/readiness")).isEqualTo(200);
                assertThat(status(port, "/actuator/health/liveness")).isEqualTo(200);
                StaffMember admin = StaffMember.create("admin", "Site Administrator", Role.ADMIN);
                app.getBean(TransactionRunner.class).run(() -> {
                    app.getBean(StaffRepository.class).insert(admin);
                    app.getBean(CredentialStore.class)
                            .setPassword(
                                    admin.id(),
                                    app.getBean(PasswordHasher.class).hash("correct horse battery"),
                                    java.time.Instant.now(),
                                    false);
                });
                ApiClient signedIn = new ApiClient(port);
                signedIn.login("admin", "correct horse battery").expect(200);
                ApiClient signingIn = new ApiClient(port);
                signingIn.get("/api/v1/auth/csrf").expect(204);

                postgres.getDockerClient()
                        .pauseContainerCmd(postgres.getContainerId())
                        .exec();
                try {
                    long started = System.nanoTime();
                    assertThat(status(port, "/actuator/health/readiness")).isEqualTo(503);
                    assertThat(status(port, "/actuator/health/liveness")).isEqualTo(200);
                    assertThatThrownBy(() -> patients.search(nobody, "lina"))
                            .isInstanceOf(StorageUnavailableException.class);
                    // Through HTTP: loading the session fails, and so does signing in. Both are a clean 503.
                    ApiClient.Response me = signedIn.get("/api/v1/auth/me");
                    assertThat(me.status()).isEqualTo(503);
                    assertThat(me.code()).isEqualTo("STORAGE_UNAVAILABLE");
                    assertThat(me.header("Retry-After")).isEqualTo("5");
                    ApiClient.Response login = signingIn.post(
                            "/api/v1/auth/login", Map.of("username", "admin", "password", "correct horse battery"));
                    assertThat(login.status()).isEqualTo(503);
                    assertThat(login.body()).doesNotContain("jdbc", "SQL", "Exception", "postgres");
                    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(20));
                } finally {
                    postgres.getDockerClient()
                            .unpauseContainerCmd(postgres.getContainerId())
                            .exec();
                }

                long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
                while (status(port, "/actuator/health/readiness") != 200 && System.nanoTime() < deadline) {
                    Thread.sleep(250);
                }
                assertThat(status(port, "/actuator/health/readiness")).isEqualTo(200);
                signedIn.get("/api/v1/auth/me").expect(200); // the session survived the outage
            }
        }
    }

    static int status(int port, String path) throws Exception {
        try (HttpClient client =
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            return client.send(
                            HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                                    .timeout(Duration.ofSeconds(15))
                                    .build(),
                            HttpResponse.BodyHandlers.discarding())
                    .statusCode();
        }
    }
}
