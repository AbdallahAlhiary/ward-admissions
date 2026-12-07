package io.github.abdallahalhiary.wardadmissions.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.OrderStatus;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Real PostgreSQL errors in the middle of multi-step operations. Unlike the injected failures in the service tests,
 * these come from the database itself (a trigger the test installs as the schema owner raises an error on a chosen
 * statement), so they travel through the JDBC driver, Spring's exception translation and {@code PostgresErrors}
 * exactly as a real failure would. After each one, nothing of the operation may remain: no admission, no stay, no
 * audit event and no used-up idempotency key.
 */
class DatabaseFailureTest {

    final Hospital h = new Hospital();
    final JdbcClient owner = h.database.ownerJdbc();
    final PatientId lina = h.registerPatient("Lina", "Haddad");

    @AfterEach
    void removeTraps() {
        owner.sql("drop trigger if exists trap on bed_stay").update();
        owner.sql("drop trigger if exists trap on audit_event").update();
        owner.sql("drop trigger if exists trap on procedure_order").update();
        owner.sql("drop function if exists trap()").update();
    }

    void trap(String table, String when, String sqlState) {
        owner.sql("""
                        create function trap() returns trigger language plpgsql as $$
                        begin
                            raise exception 'trap' using errcode = '%s';
                        end $$""".formatted(sqlState)).update();
        owner.sql("create trigger trap " + when + " on " + table + " for each row execute function trap()")
                .update();
    }

    AdmitPatient admitCommand() {
        return new AdmitPatient(
                lina,
                h.med,
                h.medBeds.getFirst(),
                h.drHaddad,
                "Pneumonia",
                h.today().plusDays(3));
    }

    @Test
    void aFailedBedStayInsertRollsBackTheWholeAdmission() {
        trap("bed_stay", "before insert", "XX000");
        IdempotencyKey key = IdempotencyKey.random();
        int auditBefore = h.auditTrail().size();

        assertThatThrownBy(() -> h.admissions.admit(h.drHaddad, key, admitCommand()))
                .isNotInstanceOf(BusinessRuleException.class);

        assertThat(count("admission")).isZero();
        assertThat(count("bed_stay")).isZero();
        assertThat(h.auditTrail()).hasSize(auditBefore);
        removeTraps();
        // The key was not used up by the failed attempt: the retry acts.
        AdmissionId id = h.admissions.admit(h.drHaddad, key, admitCommand());
        assertThat(h.admission(id).isActive()).isTrue();
    }

    @Test
    void aFailedAuditInsertRollsBackTheChangeItDescribes() {
        int keysBefore = count("idempotency_record");
        trap("audit_event", "before insert", "XX000");

        assertThatThrownBy(() -> h.admissions.admit(h.drHaddad, IdempotencyKey.random(), admitCommand()));

        assertThat(count("admission")).isZero();
        assertThat(count("bed_stay")).isZero();
        assertThat(count("idempotency_record")).isEqualTo(keysBefore);
    }

    @Test
    void aDischargeThatFailsAfterCancellingProceduresLeavesThemPending() {
        AdmissionId id = h.admitToMed(lina, 0);
        ProcedureOrderId order = h.procedures.order(
                h.drHaddad, IdempotencyKey.random(), new OrderProcedure(id, "BLOOD-CBC", Priority.ROUTINE, null, null));
        // Fails on the bed stay update, after the orders were cancelled earlier in the same transaction.
        trap("bed_stay", "before update", "XX000");

        assertThatThrownBy(() -> h.admissions.discharge(
                h.drHaddad,
                IdempotencyKey.random(),
                new DischargePatient(id, 0, DischargeDisposition.HOME, null, true)));

        assertThat(h.order(order).status()).isEqualTo(OrderStatus.PENDING);
        assertThat(h.admission(id).isActive()).isTrue();
        assertThat(h.audit(AuditAction.PATIENT_DISCHARGED)).isEmpty();
        assertThat(h.audit(AuditAction.PROCEDURE_CANCELLED)).isEmpty();
    }

    @Test
    void aSerializationOrDeadlockErrorBecomesARetryableConflict() {
        trap("bed_stay", "before insert", "40P01");

        assertThatThrownBy(() -> h.admissions.admit(h.drHaddad, IdempotencyKey.random(), admitCommand()))
                .isInstanceOfSatisfying(
                        ConflictException.class, e -> assertThat(e.reason()).isEqualTo(ConflictException.Reason.BUSY));
        assertThat(count("admission")).isZero();
    }

    /**
     * A transaction holding the bed row (as a slow admission would) makes a second admission to that bed wait. After
     * lock_timeout (5 s, as in production) the waiting request gives up with a retryable BUSY conflict instead of
     * hanging, and stores nothing.
     */
    @Test
    void aLockHeldTooLongTimesOutAsBusyInsteadOfHanging() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(h.database.appDataSource()));
        CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            JdbcClient.create(h.database.appDataSource())
                    .sql("select id from bed where id = ? for update")
                    .param(h.medBeds.getFirst().value())
                    .query(Object.class)
                    .single();
            locked.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        try {
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            long started = System.nanoTime();
            assertThatThrownBy(() -> h.admissions.admit(h.drHaddad, IdempotencyKey.random(), admitCommand()))
                    .isInstanceOfSatisfying(
                            ConflictException.class,
                            e -> assertThat(e.reason()).isEqualTo(ConflictException.Reason.BUSY));
            long waitedMillis = (System.nanoTime() - started) / 1_000_000;
            assertThat(waitedMillis).isBetween(4_500L, 10_000L);
            assertThat(count("admission")).isZero();
        } finally {
            release.countDown();
            holder.get(20, TimeUnit.SECONDS);
        }
    }

    int count(String table) {
        return owner.sql("select count(*) from " + table).query(Integer.class).single();
    }
}
