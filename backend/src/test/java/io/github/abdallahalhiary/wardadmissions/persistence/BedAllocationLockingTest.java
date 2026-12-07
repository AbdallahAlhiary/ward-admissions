package io.github.abdallahalhiary.wardadmissions.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.PostgresTestcontainer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Stage 1 feasibility check for the bed allocation design, run against real PostgreSQL 18.
 *
 * <p>The design has two layers: the service picks a free bed with {@code FOR UPDATE SKIP LOCKED} so concurrent
 * admissions spread over the free beds instead of queueing on one row, and partial unique indexes on active
 * admissions make a double booking impossible even if a code path forgets the lock. This test uses a reduced schema
 * of its own; the production tables come in Stage 3 and get their own tests.
 *
 * <p>The first version of this test found a real race: under READ COMMITTED the candidate query's
 * {@code NOT EXISTS} uses the statement's snapshot, so a transaction that wins a bed's lock just after another
 * transaction committed an admission to it still thinks the bed is free, and only the unique index stops it. The
 * strategy below re-checks occupancy after taking the lock, which turns that case into "try the next bed".
 */
class BedAllocationLockingTest {

    private static final int CONCURRENT_REQUESTS = 24;
    /** Races are probabilistic; repetition is what makes a pass meaningful. */
    private static final int REPETITIONS = 25;

    private static final String UNIQUE_VIOLATION = "23505";

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PostgresTestcontainer.IMAGE);

    @BeforeAll
    static void start() {
        POSTGRES.start();
    }

    @AfterAll
    static void stop() {
        POSTGRES.stop();
    }

    @BeforeEach
    void createSchema() throws SQLException {
        try (Connection c = connect();
                Statement s = c.createStatement()) {
            s.execute("drop schema if exists spike cascade");
            s.execute("create schema spike");
            s.execute("set search_path to spike");
            s.execute("""
                    create table bed (
                        id         bigint primary key,
                        section_id int    not null,
                        status     text   not null check (status in ('AVAILABLE', 'OUT_OF_SERVICE'))
                    )""");
            s.execute("create table patient (id bigint primary key)");
            s.execute("""
                    create table admission (
                        id         bigint generated always as identity primary key,
                        patient_id bigint not null references patient,
                        bed_id     bigint not null references bed,
                        status     text   not null check (status in ('ACTIVE', 'DISCHARGED'))
                    )""");
            s.execute("create unique index one_active_admission_per_bed on admission (bed_id) where status = 'ACTIVE'");
            s.execute(
                    "create unique index one_active_admission_per_patient on admission (patient_id) where status = 'ACTIVE'");
            s.execute("insert into patient select g from generate_series(1, 100) g");
        }
    }

    @RepeatedTest(REPETITIONS)
    void concurrentAdmissionsForTheLastFreeBedProduceExactlyOneAdmission() throws Exception {
        insertBeds(1, 1, 3);
        insertActiveAdmission(91, 1);
        insertActiveAdmission(92, 2);
        // bed 3 is the only free bed in section 1

        List<Outcome> outcomes = runConcurrently(i -> admitToAnyFreeBed(i + 1, 1));

        assertThat(outcomes).filteredOn(o -> o == Outcome.ADMITTED).hasSize(1);
        assertThat(outcomes).filteredOn(o -> o == Outcome.NO_FREE_BED).hasSize(CONCURRENT_REQUESTS - 1);
        assertThat(activeAdmissionsOnBed(3)).isEqualTo(1);
    }

    @RepeatedTest(REPETITIONS)
    void concurrentAdmissionsAreSpreadAcrossFreeBedsWithoutWaiting() throws Exception {
        insertBeds(1, 1, 10);

        List<Outcome> outcomes = runConcurrently(i -> admitToAnyFreeBed(i + 1, 1));

        assertThat(outcomes).filteredOn(o -> o == Outcome.ADMITTED).hasSize(10);
        // Every request gets a definite answer: no request fails on the unique index.
        assertThat(outcomes).filteredOn(o -> o == Outcome.NO_FREE_BED).hasSize(CONCURRENT_REQUESTS - 10);
        assertThat(count("select count(*) from admission where status = 'ACTIVE'"))
                .isEqualTo(10);
        assertThat(count("select count(distinct bed_id) from admission where status = 'ACTIVE'"))
                .isEqualTo(10);
    }

    @Test
    void indexRejectsDoubleBookingEvenWithoutTheLock() throws Exception {
        insertBeds(1, 1, 1);

        // A careless code path: no lock, every request targets bed 1 directly.
        List<Outcome> outcomes = runConcurrently(i -> insertAdmissionWithoutLock(i + 1, 1));

        assertThat(outcomes).filteredOn(o -> o == Outcome.ADMITTED).hasSize(1);
        assertThat(outcomes)
                .filteredOn(o -> o == Outcome.REJECTED_BY_CONSTRAINT)
                .hasSize(CONCURRENT_REQUESTS - 1);
        assertThat(activeAdmissionsOnBed(1)).isEqualTo(1);
    }

    @Test
    void samePatientCannotHoldTwoActiveAdmissions() throws Exception {
        insertBeds(1, 1, 2);

        List<Outcome> outcomes = runConcurrently(i -> insertAdmissionWithoutLock(7, 1 + (i % 2)));

        assertThat(outcomes).filteredOn(o -> o == Outcome.ADMITTED).hasSize(1);
        assertThat(count("select count(*) from admission where patient_id = 7 and status = 'ACTIVE'"))
                .isEqualTo(1);
    }

    @Test
    void outOfServiceBedsAreNeverAllocated() throws Exception {
        insertBeds(1, 1, 1);
        execute("update bed set status = 'OUT_OF_SERVICE' where id = 1");

        assertThat(admitToAnyFreeBed(1, 1)).isEqualTo(Outcome.NO_FREE_BED);
    }

    @Test
    void dischargedAdmissionReleasesTheBed() throws Exception {
        insertBeds(1, 1, 1);
        assertThat(admitToAnyFreeBed(1, 1)).isEqualTo(Outcome.ADMITTED);
        assertThat(admitToAnyFreeBed(2, 1)).isEqualTo(Outcome.NO_FREE_BED);

        execute("update admission set status = 'DISCHARGED' where patient_id = 1");

        assertThat(admitToAnyFreeBed(2, 1)).isEqualTo(Outcome.ADMITTED);
        assertThatThrownBy(() -> insertActiveAdmission(2, 1))
                .isInstanceOf(SQLException.class)
                .extracting(e -> ((SQLException) e).getSQLState())
                .isEqualTo(UNIQUE_VIOLATION);
    }

    // --- the allocation strategy under test --------------------------------------------------------------------

    private Outcome admitToAnyFreeBed(long patientId, int sectionId) throws SQLException {
        try (Connection c = connect()) {
            c.setAutoCommit(false);
            try {
                List<Long> skipped = new ArrayList<>();
                while (true) {
                    OptionalLong bed = lockCandidateBed(c, sectionId, skipped);
                    if (bed.isEmpty()) {
                        c.rollback();
                        return Outcome.NO_FREE_BED;
                    }
                    // The candidate query ran on a snapshot taken before we got the lock, so an
                    // admission committed in between is invisible to it. Now that we hold the bed's
                    // row lock, a new statement sees every committed admission for that bed.
                    if (isOccupied(c, bed.getAsLong())) {
                        skipped.add(bed.getAsLong());
                        continue;
                    }
                    insertAdmission(c, patientId, bed.getAsLong());
                    c.commit();
                    return Outcome.ADMITTED;
                }
            } catch (SQLException e) {
                c.rollback();
                if (UNIQUE_VIOLATION.equals(e.getSQLState())) {
                    return Outcome.REJECTED_BY_CONSTRAINT;
                }
                throw e;
            }
        }
    }

    private static OptionalLong lockCandidateBed(Connection c, int sectionId, List<Long> skipped) throws SQLException {
        String sql = """
                select b.id
                  from spike.bed b
                 where b.section_id = ?
                   and b.status = 'AVAILABLE'
                   and b.id <> all (?)
                   and not exists (select 1 from spike.admission a where a.bed_id = b.id and a.status = 'ACTIVE')
                 order by b.id
                 limit 1
                   for update of b skip locked""";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, sectionId);
            ps.setArray(2, c.createArrayOf("bigint", skipped.toArray()));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? OptionalLong.of(rs.getLong(1)) : OptionalLong.empty();
            }
        }
    }

    private static boolean isOccupied(Connection c, long bedId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "select exists (select 1 from spike.admission where bed_id = ? and status = 'ACTIVE')")) {
            ps.setLong(1, bedId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    // --- helpers ---------------------------------------------------------------------------------------------

    private Outcome insertAdmissionWithoutLock(long patientId, long bedId) throws SQLException {
        try (Connection c = connect()) {
            insertAdmission(c, patientId, bedId);
            return Outcome.ADMITTED;
        } catch (SQLException e) {
            if (UNIQUE_VIOLATION.equals(e.getSQLState())) {
                return Outcome.REJECTED_BY_CONSTRAINT;
            }
            throw e;
        }
    }

    private static void insertAdmission(Connection c, long patientId, long bedId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "insert into spike.admission (patient_id, bed_id, status) values (?, ?, 'ACTIVE')")) {
            ps.setLong(1, patientId);
            ps.setLong(2, bedId);
            ps.executeUpdate();
        }
    }

    private void insertActiveAdmission(long patientId, long bedId) throws SQLException {
        try (Connection c = connect()) {
            insertAdmission(c, patientId, bedId);
        }
    }

    private void insertBeds(int sectionId, long firstId, long lastId) throws SQLException {
        execute("insert into bed select g, " + sectionId + ", 'AVAILABLE' from generate_series(" + firstId + ", "
                + lastId + ") g");
    }

    private long activeAdmissionsOnBed(long bedId) throws SQLException {
        return count("select count(*) from admission where status = 'ACTIVE' and bed_id = " + bedId);
    }

    private long count(String sql) throws SQLException {
        try (Connection c = connect();
                Statement s = c.createStatement();
                ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private void execute(String sql) throws SQLException {
        try (Connection c = connect();
                Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static Connection connect() throws SQLException {
        Connection c =
                DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        try (Statement s = c.createStatement()) {
            s.execute("set search_path to spike");
        }
        return c;
    }

    /** Starts every request at the same moment so the database sees real contention. */
    private static List<Outcome> runConcurrently(Attempt attempt) throws Exception {
        CountDownLatch ready = new CountDownLatch(CONCURRENT_REQUESTS);
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_REQUESTS)) {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (int i = 0; i < CONCURRENT_REQUESTS; i++) {
                int index = i;
                Callable<Outcome> task = () -> {
                    ready.countDown();
                    go.await();
                    return attempt.run(index);
                };
                futures.add(pool.submit(task));
            }
            ready.await();
            go.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> f : futures) {
                outcomes.add(f.get());
            }
            return outcomes;
        }
    }

    @FunctionalInterface
    private interface Attempt {
        Outcome run(int index) throws SQLException;
    }

    private enum Outcome {
        ADMITTED,
        NO_FREE_BED,
        REJECTED_BY_CONSTRAINT
    }
}
