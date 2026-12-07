package io.github.abdallahalhiary.wardadmissions.support.memory;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureType;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyStore;
import io.github.abdallahalhiary.wardadmissions.shared.application.TransactionRunner;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Room;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Test double for the database. All data lives in maps of immutable values; a transaction holds one lock (so
 * transactions are serialisable) and restores a snapshot of every map if the work throws, which gives the services the
 * same all-or-nothing behaviour PostgreSQL will. Repositories refuse to be used outside a transaction, which catches a
 * service that reads or writes without one.
 *
 * <p>What this double does not prove is that the PostgreSQL adapters take the right row locks; that is covered by the
 * locking tests against a real database, and the same service tests are meant to run against those adapters in Stage 3.
 */
public final class InMemoryStore implements TransactionRunner {

    final ReentrantLock lock = new ReentrantLock(true);

    Map<PatientId, Patient> patients = new LinkedHashMap<>();
    Map<StaffId, StaffMember> staff = new LinkedHashMap<>();
    Map<WardId, Ward> wards = new LinkedHashMap<>();
    Map<RoomId, Room> rooms = new LinkedHashMap<>();
    Map<BedId, Bed> beds = new LinkedHashMap<>();
    Map<AdmissionId, Admission> admissions = new LinkedHashMap<>();
    Map<ProcedureOrderId, ProcedureOrder> orders = new LinkedHashMap<>();
    Map<ProcedureCode, ProcedureType> procedureTypes = new LinkedHashMap<>();
    List<AuditEvent> audit = new ArrayList<>();
    Map<String, Idempotent> idempotency = new LinkedHashMap<>();
    long hospitalNumberSequence = 0;

    private volatile Predicate<String> failWhen = op -> false;

    record Idempotent(IdempotencyKey key, StaffId actor, IdempotencyStore.Outcome outcome) {}

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        if (lock.isHeldByCurrentThread()) {
            return work.get(); // joins the surrounding transaction, like REQUIRED propagation
        }
        lock.lock();
        Snapshot before = snapshot();
        try {
            return work.get();
        } catch (RuntimeException | Error e) {
            restore(before);
            throw e;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Makes the named operation (for example {@code "audit:PATIENT_ADMITTED"} or {@code "insert:admission"}) throw, as
     * a database error would, until cleared with {@code failWhen(op -> false)}.
     */
    public void failWhen(Predicate<String> operation) {
        this.failWhen = operation;
    }

    void touch(String operation) {
        if (!lock.isHeldByCurrentThread()) {
            throw new IllegalStateException(operation + " called outside a transaction");
        }
        if (failWhen.test(operation)) {
            throw new InjectedFailure(operation);
        }
    }

    /** Reads committed data for assertions in tests, outside any service. */
    public <T> T read(Supplier<T> query) {
        return inTransaction(query);
    }

    public List<AuditEvent> auditTrail() {
        return read(() -> List.copyOf(audit));
    }

    private Snapshot snapshot() {
        return new Snapshot(
                new LinkedHashMap<>(patients),
                new LinkedHashMap<>(staff),
                new LinkedHashMap<>(wards),
                new LinkedHashMap<>(rooms),
                new LinkedHashMap<>(beds),
                new LinkedHashMap<>(admissions),
                new LinkedHashMap<>(orders),
                new LinkedHashMap<>(procedureTypes),
                new ArrayList<>(audit),
                new LinkedHashMap<>(idempotency),
                hospitalNumberSequence);
    }

    private void restore(Snapshot s) {
        patients = s.patients;
        staff = s.staff;
        wards = s.wards;
        rooms = s.rooms;
        beds = s.beds;
        admissions = s.admissions;
        orders = s.orders;
        procedureTypes = s.procedureTypes;
        audit = s.audit;
        idempotency = s.idempotency;
        // Like a PostgreSQL sequence, the hospital number counter is not rolled back: numbers may have gaps.
    }

    private record Snapshot(
            Map<PatientId, Patient> patients,
            Map<StaffId, StaffMember> staff,
            Map<WardId, Ward> wards,
            Map<RoomId, Room> rooms,
            Map<BedId, Bed> beds,
            Map<AdmissionId, Admission> admissions,
            Map<ProcedureOrderId, ProcedureOrder> orders,
            Map<ProcedureCode, ProcedureType> procedureTypes,
            List<AuditEvent> audit,
            Map<String, Idempotent> idempotency,
            long hospitalNumberSequence) {}

    /** A simulated database failure. */
    public static final class InjectedFailure extends RuntimeException {
        private static final long serialVersionUID = 1L;

        InjectedFailure(String operation) {
            super("injected failure at " + operation);
        }
    }
}
