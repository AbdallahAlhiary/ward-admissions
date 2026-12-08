package io.github.abdallahalhiary.wardadmissions.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.PostgresTestcontainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The schema's own guarantees, tested with plain SQL on PostgreSQL 18 and the real Flyway migrations: what the
 * database refuses even if the application tried to write it. These are the backstops behind the service rules.
 */
class SchemaConstraintsTest {

    static final String UNIQUE = "23505";
    static final String FOREIGN_KEY = "23503";
    static final String CHECK = "23514";
    static final String EXCLUSION = "23P01";
    static final String DEADLOCK = "40P01";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresTestcontainer.IMAGE);

    static final Instant T0 = Instant.parse("2026-03-02T08:00:00Z");

    UUID doctor;
    UUID ward;
    UUID otherWard;
    UUID room;
    UUID bed1;
    UUID bed2;
    UUID otherWardBed;
    int patients;

    @BeforeAll
    static void start() {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .load()
                .migrate();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @BeforeEach
    void seed() throws SQLException {
        try (Connection c = connect();
                Statement s = c.createStatement()) {
            s.execute("set session_replication_role = replica"); // skip triggers while clearing, incl. audit
            s.execute("""
                    truncate procedure_order, bed_stay, admission, patient, bed, room, staff_ward, ward,
                             staff_credential, staff_member, procedure_type, idempotency_record, audit_event,
                             spring_session_attributes, spring_session, login_throttle""");
            s.execute("set session_replication_role = origin");
        }
        doctor = UUID.randomUUID();
        ward = UUID.randomUUID();
        otherWard = UUID.randomUUID();
        room = UUID.randomUUID();
        bed1 = UUID.randomUUID();
        bed2 = UUID.randomUUID();
        otherWardBed = UUID.randomUUID();
        UUID otherRoom = UUID.randomUUID();
        run(
                "insert into staff_member (id, username, display_name, role) values (?, 'r.haddad', 'Dr Haddad', 'DOCTOR')",
                doctor);
        run("insert into ward (id, code, name) values (?, 'MED', 'Medicine'), (?, 'SURG', 'Surgery')", ward, otherWard);
        run(
                "insert into room (id, ward_id, name) values (?, ?, 'Room 1'), (?, ?, 'Room 1')",
                room,
                ward,
                otherRoom,
                otherWard);
        run(
                "insert into bed (id, ward_id, room_id, label) values (?, ?, ?, 'M-1'), (?, ?, ?, 'M-2'), (?, ?, ?, 'S-1')",
                bed1,
                ward,
                room,
                bed2,
                ward,
                room,
                otherWardBed,
                otherWard,
                otherRoom);
        run("insert into procedure_type (code, name) values ('BLOOD-CBC', 'Full blood count')");
    }

    @Test
    void migrationsCreateTheCoreTables() throws SQLException {
        try (Connection c = connect();
                var rs = c.createStatement().executeQuery("""
                        select table_name from information_schema.tables
                        where table_schema = 'public' and table_type = 'BASE TABLE' order by 1""")) {
            List<String> tables = new ArrayList<>();
            while (rs.next()) tables.add(rs.getString(1));
            assertThat(tables)
                    .contains(
                            "admission",
                            "audit_event",
                            "bed",
                            "bed_stay",
                            "idempotency_record",
                            "patient",
                            "procedure_order",
                            "procedure_type",
                            "room",
                            "staff_member",
                            "staff_ward",
                            "ward");
        }
    }

    @Test
    void aPatientHasAtMostOneActiveAdmission() {
        UUID p = patient();
        tx(c -> admit(c, p, bed1, T0));
        refused(UNIQUE, () -> tx(c -> admit(c, p, bed2, T0)));
    }

    @Test
    void stayHistoryOnOneBedNeverOverlaps() {
        UUID first = UUID.randomUUID();
        tx(c -> {
            admitWithId(c, first, patient(), bed1, T0);
            // discharged two hours later
            exec(c, "update bed_stay set ended_at = ? where admission_id = ?", ts(T0.plusSeconds(7200)), first);
            exec(c, """
                    update admission set status = 'DISCHARGED', discharged_at = ?, discharge_disposition = 'HOME',
                    discharged_by = ? where id = ?""", ts(T0.plusSeconds(7200)), doctor, first);
        });
        // A stay that starts while the first was still running is refused, even though the first is history now.
        refused(EXCLUSION, () -> tx(c -> admit(c, patient(), bed1, T0.plusSeconds(3600))));
        // Starting exactly when the previous stay ended is fine.
        tx(c -> admit(c, patient(), bed1, T0.plusSeconds(7200)));
    }

    /**
     * Without any locking in the application, the exclusion constraint alone still lets exactly one of sixteen
     * simultaneous admissions to one bed commit. PostgreSQL resolves the waiting transactions either by reporting the
     * overlap or, when several waiters block each other inside the index, as a deadlock; both roll back. The deadlocks
     * are why the application locks the bed row first (next test).
     */
    @RepeatedTest(5)
    void sixteenSimultaneousAdmissionsToOneBedCommitOnce() throws Exception {
        List<String> outcomes = raceForBed1(false);
        assertThat(outcomes).containsOnlyOnce("OK");
        assertThat(outcomes).filteredOn(o -> !o.equals("OK")).allMatch(o -> o.equals(EXCLUSION) || o.equals(DEADLOCK));
    }

    /** With the bed row locked first, as the application does, the losers queue and get a clean overlap error. */
    @RepeatedTest(5)
    void lockingTheBedFirstTurnsTheRaceIntoAQueue() throws Exception {
        List<String> outcomes = raceForBed1(true);
        assertThat(outcomes).containsOnlyOnce("OK");
        assertThat(outcomes).filteredOn(o -> !o.equals("OK")).containsOnly(EXCLUSION);
    }

    List<String> raceForBed1(boolean lockBedFirst) throws Exception {
        List<UUID> ps = new ArrayList<>();
        for (int i = 0; i < 16; i++) ps.add(patient());
        CountDownLatch go = new CountDownLatch(1);
        List<String> outcomes = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            List<Future<String>> fs = new ArrayList<>();
            for (UUID p : ps) {
                Callable<String> task = () -> {
                    go.await();
                    try {
                        tx(c -> {
                            if (lockBedFirst) {
                                exec(c, "select id from bed where id = ? for update", bed1);
                            }
                            admit(c, p, bed1, T0);
                        });
                        return "OK";
                    } catch (RuntimeException e) {
                        return ((SQLException) e.getCause()).getSQLState();
                    }
                };
                fs.add(pool.submit(task));
            }
            go.countDown();
            for (Future<String> f : fs) outcomes.add(f.get());
        }
        return outcomes;
    }

    @Test
    void aBedBelongsToItsRoomsWardAndAStayToItsBedsWard() {
        refused(
                FOREIGN_KEY,
                () -> run(
                        "insert into bed (id, ward_id, room_id, label) values (?, ?, ?, 'X-1')",
                        UUID.randomUUID(),
                        otherWard,
                        room));
        refused(
                FOREIGN_KEY,
                () -> tx(c -> {
                    UUID id = UUID.randomUUID();
                    insertAdmission(c, id, patient(), T0);
                    exec(
                            c,
                            "insert into bed_stay (admission_id, seq, bed_id, ward_id, started_at) values (?, 1, ?, ?, ?)",
                            id,
                            bed1,
                            otherWard,
                            ts(T0));
                }));
    }

    @Test
    void anAdmissionWithoutItsOpenStayCannotCommit() {
        refused(CHECK, () -> tx(c -> insertAdmission(c, UUID.randomUUID(), patient(), T0)));
    }

    @Test
    void aDischargeMustCloseTheStayAndRecordWhoAndHow() {
        UUID id = UUID.randomUUID();
        tx(c -> admitWithId(c, id, patient(), bed1, T0));
        // Discharge fields missing: row check.
        refused(CHECK, () -> run("update admission set status = 'DISCHARGED' where id = ?", id));
        // Stay left open: deferred check at commit.
        refused(CHECK, () -> run("""
                update admission set status = 'DISCHARGED', discharged_at = ?, discharge_disposition = 'HOME',
                discharged_by = ? where id = ?""", ts(T0.plusSeconds(60)), doctor, id));
        // Discharged before admitted.
        refused(
                CHECK,
                () -> tx(c -> {
                    exec(c, "update bed_stay set ended_at = ? where admission_id = ?", ts(T0), id);
                    exec(c, """
                    update admission set status = 'DISCHARGED', discharged_at = ?, discharge_disposition = 'HOME',
                    discharged_by = ? where id = ?""", ts(T0.minusSeconds(60)), doctor, id);
                }));
    }

    @Test
    void pendingProceduresBlockDischargeAndOrdersFreezeAfterIt() {
        UUID p = patient();
        UUID adm = UUID.randomUUID();
        UUID order = UUID.randomUUID();
        tx(c -> {
            admitWithId(c, adm, p, bed1, T0);
            exec(c, """
                    insert into procedure_order (id, admission_id, patient_id, code, priority, due_at, ordered_by,
                    ordered_at) values (?, ?, ?, 'BLOOD-CBC', 'STAT', ?, ?, ?)""", order, adm, p, ts(T0), doctor, ts(T0));
        });
        refused(CHECK, () -> tx(c -> discharge(c, adm, T0.plusSeconds(600))));
        tx(c -> {
            exec(c, """
                    update procedure_order set status = 'CANCELLED', closed_by = ?, closed_at = ?,
                    closing_note = 'Cancelled at discharge', version = version + 1 where id = ?""", doctor, ts(T0.plusSeconds(600)), order);
            discharge(c, adm, T0.plusSeconds(600));
        });
        refused(CHECK, () -> run("update procedure_order set status = 'COMPLETED' where id = ?", order));
    }

    @Test
    void ordersCannotPointAtAnotherPatientsAdmission() {
        UUID adm = UUID.randomUUID();
        tx(c -> admitWithId(c, adm, patient(), bed1, T0));
        refused(FOREIGN_KEY, () -> run("""
                insert into procedure_order (id, admission_id, patient_id, code, priority, due_at, ordered_by,
                ordered_at) values (?, ?, ?, 'BLOOD-CBC', 'STAT', ?, ?, ?)""", UUID.randomUUID(), adm, patient(), ts(T0), doctor, ts(T0)));
    }

    @Test
    void rowsAreInternallyConsistent() {
        refused(CHECK, () -> run("update bed set status = 'OUT_OF_SERVICE' where id = ?", bed1));
        refused(CHECK, () -> run("""
                insert into patient (id, hospital_number, given_name, family_name, name_key, date_of_birth, sex,
                registered_at) values (?, 'WA-12-3', 'A', 'B', 'a b', '1980-01-01', 'FEMALE', now())""", UUID.randomUUID()));
        refused(CHECK, () -> run("insert into ward (id, code, name) values (?, 'icu', 'ICU')", UUID.randomUUID()));
        refused(
                UNIQUE,
                () -> run(
                        "insert into bed (id, ward_id, room_id, label) values (?, ?, ?, 'm-1')",
                        UUID.randomUUID(),
                        ward,
                        room));
    }

    @Test
    void theAuditTrailCanOnlyGrow() {
        UUID id = UUID.randomUUID();
        run("""
                insert into audit_event (id, occurred_at, actor_id, action, subject_type, subject_id, details)
                values (?, now(), ?, 'BED_CREATED', 'bed', 'x', '{"bed":"M-1"}')""", id, doctor);
        refused(CHECK, () -> run("update audit_event set action = 'WARD_CREATED' where id = ?", id));
        refused(CHECK, () -> run("delete from audit_event where id = ?", id));
        refused(CHECK, () -> run("truncate audit_event"));
        refused(CHECK, () -> run("""
                insert into audit_event (id, occurred_at, actor_id, action, subject_type, subject_id, details)
                values (?, now(), ?, 'X', 'bed', 'x', '[]')""", UUID.randomUUID(), doctor));
    }

    @Test
    void anIdempotencyKeyIsClaimedOncePerUser() {
        UUID key = UUID.randomUUID();
        String claim = """
                insert into idempotency_record (actor_id, idempotency_key, operation, fingerprint, created_at)
                values (?, ?, 'admit', repeat('a', 64), now())""";
        run(claim, doctor, key);
        refused(UNIQUE, () -> run(claim, doctor, key));
        run(claim, UUID.randomUUID(), key);
    }

    // -- helpers
    // --------------------------------------------------------------------------------------------------------

    UUID patient() {
        UUID id = UUID.randomUUID();
        int n = ++patients;
        String digits = "%07d".formatted(n);
        run(
                """
                insert into patient (id, hospital_number, given_name, family_name, name_key, date_of_birth, sex,
                registered_at) values (?, ?, 'Test', ?, ?, ?, 'UNKNOWN', ?)""",
                id,
                "WA-" + digits + "-0",
                "Patient" + n,
                "test patient" + n,
                java.sql.Date.valueOf(LocalDate.of(1980, 1, 1)),
                ts(T0));
        return id;
    }

    void admit(Connection c, UUID patient, UUID bed, Instant at) throws SQLException {
        admitWithId(c, UUID.randomUUID(), patient, bed, at);
    }

    void admitWithId(Connection c, UUID id, UUID patient, UUID bed, Instant at) throws SQLException {
        insertAdmission(c, id, patient, at);
        exec(
                c,
                "insert into bed_stay (admission_id, seq, bed_id, ward_id, started_at) values (?, 1, ?, ?, ?)",
                id,
                bed,
                ward,
                ts(at));
    }

    void insertAdmission(Connection c, UUID id, UUID patient, Instant at) throws SQLException {
        exec(c, """
                insert into admission (id, patient_id, attending_doctor_id, admitted_by, reason, admitted_at,
                expected_discharge_date, status) values (?, ?, ?, ?, 'Test', ?, ?, 'ACTIVE')""", id, patient, doctor, doctor, ts(at), java.sql.Date.valueOf(LocalDate.of(2026, 3, 9)));
    }

    void discharge(Connection c, UUID admission, Instant at) throws SQLException {
        exec(c, "update bed_stay set ended_at = ? where admission_id = ? and ended_at is null", ts(at), admission);
        exec(c, """
                update admission set status = 'DISCHARGED', discharged_at = ?, discharge_disposition = 'HOME',
                discharged_by = ?, version = version + 1 where id = ?""", ts(at), doctor, admission);
    }

    static Timestamp ts(Instant i) {
        return Timestamp.from(i);
    }

    static Connection connect() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    interface Work {
        void run(Connection c) throws SQLException;
    }

    /** Runs the statements in one transaction; deferred constraints are checked at the commit. */
    static void tx(Work work) {
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            try {
                work.run(c);
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    static void run(String sql, Object... args) {
        tx(c -> exec(c, sql, args));
    }

    static void exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            ps.execute();
        }
    }

    static void refused(String sqlState, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOf(RuntimeException.class)
                .satisfies(e ->
                        assertThat(((SQLException) e.getCause()).getSQLState()).isEqualTo(sqlState));
    }
}
