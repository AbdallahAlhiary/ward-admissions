package io.github.abdallahalhiary.wardadmissions.support.memory;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.domain.HospitalNumber;
import io.github.abdallahalhiary.wardadmissions.patient.domain.NameKey;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalog;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureType;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyStore;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Room;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Repository implementations over {@link InMemoryStore}. One class per port, nested, to keep the double in one place. */
public final class InMemoryRepositories {

    private InMemoryRepositories() {}

    public static final class Patients implements PatientRepository {
        private final InMemoryStore db;

        public Patients(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public Optional<Patient> findById(PatientId id) {
            db.touch("read:patient");
            return Optional.ofNullable(db.patients.get(id));
        }

        @Override
        public Optional<Patient> findByHospitalNumber(HospitalNumber number) {
            db.touch("read:patient");
            return db.patients.values().stream()
                    .filter(p -> p.hospitalNumber().equals(number))
                    .findFirst();
        }

        @Override
        public List<Patient> findByNameKeyAndBirthDate(NameKey nameKey, LocalDate dateOfBirth) {
            db.touch("read:patient");
            return db.patients.values().stream()
                    .filter(p -> p.details().nameKey().equals(nameKey)
                            && p.details().dateOfBirth().equals(dateOfBirth))
                    .toList();
        }

        @Override
        public List<Patient> searchByName(NameKey query, int limit) {
            db.touch("read:patient");
            List<String> words = Arrays.asList(query.value().split(" "));
            return db.patients.values().stream()
                    .filter(p -> {
                        List<String> name =
                                Arrays.asList(p.details().nameKey().value().split(" "));
                        return words.stream().allMatch(w -> name.stream().anyMatch(n -> n.startsWith(w)));
                    })
                    .sorted(Comparator.comparing((Patient p) -> p.details().familyName())
                            .thenComparing(p -> p.details().givenName()))
                    .limit(limit)
                    .toList();
        }

        @Override
        public HospitalNumber nextHospitalNumber() {
            db.touch("sequence:hospitalNumber");
            return HospitalNumber.fromSequence(++db.hospitalNumberSequence);
        }

        @Override
        public void insert(Patient patient) {
            db.touch("insert:patient");
            db.patients.put(patient.id(), patient);
        }

        @Override
        public Patient update(Patient patient) {
            db.touch("update:patient");
            Patient stored = lock(patient.id());
            Versioned.requireVersion("patient", patient.id(), patient.version(), stored.version());
            Patient next = patient.withVersion(stored.version() + 1);
            db.patients.put(next.id(), next);
            return next;
        }

        @Override
        public Patient lock(PatientId id) {
            db.touch("lock:patient");
            return Optional.ofNullable(db.patients.get(id)).orElseThrow(() -> new NotFoundException("patient", id));
        }

        @Override
        public void lockRegistration(NameKey nameKey, LocalDate dateOfBirth) {
            db.touch("lock:registration");
        }
    }

    public static final class StaffMembers implements StaffRepository {
        private final InMemoryStore db;

        public StaffMembers(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public Optional<StaffMember> findById(StaffId id) {
            db.touch("read:staff");
            return Optional.ofNullable(db.staff.get(id));
        }

        @Override
        public Optional<StaffMember> findByUsername(String username) {
            db.touch("read:staff");
            return db.staff.values().stream()
                    .filter(s -> s.username().equals(username))
                    .findFirst();
        }

        @Override
        public List<StaffMember> all() {
            db.touch("read:staff");
            return List.copyOf(db.staff.values());
        }

        @Override
        public void insert(StaffMember member) {
            db.touch("insert:staff");
            db.staff.put(member.id(), member);
        }

        @Override
        public StaffMember update(StaffMember member) {
            db.touch("update:staff");
            StaffMember stored = lock(member.id());
            Versioned.requireVersion("staff member", member.id(), member.version(), stored.version());
            StaffMember next = member.withVersion(stored.version() + 1);
            db.staff.put(next.id(), next);
            return next;
        }

        @Override
        public StaffMember lock(StaffId id) {
            db.touch("lock:staff");
            return Optional.ofNullable(db.staff.get(id)).orElseThrow(() -> new NotFoundException("staff member", id));
        }
    }

    public static final class Wards implements WardRepository {
        private final InMemoryStore db;

        public Wards(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public void insertWard(Ward ward) {
            db.touch("insert:ward");
            db.wards.put(ward.id(), ward);
        }

        @Override
        public Optional<Ward> findWard(WardId id) {
            db.touch("read:ward");
            return Optional.ofNullable(db.wards.get(id));
        }

        @Override
        public Optional<Ward> findWardByCode(String code) {
            db.touch("read:ward");
            return db.wards.values().stream().filter(w -> w.code().equals(code)).findFirst();
        }

        @Override
        public List<Ward> allWards() {
            db.touch("read:ward");
            return List.copyOf(db.wards.values());
        }

        @Override
        public void insertRoom(Room room) {
            db.touch("insert:room");
            db.rooms.put(room.id(), room);
        }

        @Override
        public Optional<Room> findRoom(RoomId id) {
            db.touch("read:room");
            return Optional.ofNullable(db.rooms.get(id));
        }

        @Override
        public List<Room> roomsInWard(WardId ward) {
            db.touch("read:room");
            return db.rooms.values().stream()
                    .filter(r -> r.wardId().equals(ward))
                    .toList();
        }

        @Override
        public void insertBed(Bed bed) {
            db.touch("insert:bed");
            db.beds.put(bed.id(), bed);
        }

        @Override
        public Optional<Bed> findBed(BedId id) {
            db.touch("read:bed");
            return Optional.ofNullable(db.beds.get(id));
        }

        @Override
        public List<Bed> bedsInWard(WardId ward) {
            db.touch("read:bed");
            return db.beds.values().stream()
                    .filter(b -> b.wardId().equals(ward))
                    .toList();
        }

        @Override
        public Bed updateBed(Bed bed) {
            db.touch("update:bed");
            Bed stored = lockBed(bed.id());
            Versioned.requireVersion("bed", bed.id(), bed.version(), stored.version());
            Bed next = bed.withVersion(stored.version() + 1);
            db.beds.put(next.id(), next);
            return next;
        }

        @Override
        public Bed lockBed(BedId id) {
            db.touch("lock:bed");
            return Optional.ofNullable(db.beds.get(id)).orElseThrow(() -> new NotFoundException("bed", id));
        }

        @Override
        public Optional<Bed> lockAnyFreeBed(WardId ward) {
            db.touch("lock:bed");
            Set<BedId> occupied = db.admissions.values().stream()
                    .filter(Admission::isActive)
                    .map(Admission::currentBed)
                    .collect(java.util.stream.Collectors.toSet());
            return db.beds.values().stream()
                    .filter(b -> b.wardId().equals(ward) && b.inService() && !occupied.contains(b.id()))
                    .min(Comparator.comparing(Bed::label));
        }
    }

    public static final class Admissions implements AdmissionRepository {
        private final InMemoryStore db;

        public Admissions(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public Optional<Admission> findById(AdmissionId id) {
            db.touch("read:admission");
            return Optional.ofNullable(db.admissions.get(id));
        }

        @Override
        public Optional<Admission> findActiveByPatient(PatientId patient) {
            db.touch("read:admission");
            return db.admissions.values().stream()
                    .filter(a -> a.isActive() && a.patientId().equals(patient))
                    .findFirst();
        }

        @Override
        public Optional<Admission> findActiveByBed(BedId bed) {
            db.touch("read:admission");
            return db.admissions.values().stream()
                    .filter(a -> a.isActive() && bed.equals(a.currentBed()))
                    .findFirst();
        }

        @Override
        public List<Admission> findByPatient(PatientId patient) {
            db.touch("read:admission");
            return db.admissions.values().stream()
                    .filter(a -> a.patientId().equals(patient))
                    .sorted(Comparator.comparing(Admission::admittedAt).reversed())
                    .toList();
        }

        @Override
        public List<Admission> findActiveInWard(WardId ward) {
            db.touch("read:admission");
            return db.admissions.values().stream()
                    .filter(a -> a.isActive() && ward.equals(a.currentWard()))
                    .toList();
        }

        @Override
        public long countActiveAttendedBy(StaffId doctor) {
            db.touch("read:admission");
            return db.admissions.values().stream()
                    .filter(a -> a.isActive() && a.attendingDoctorId().equals(doctor))
                    .count();
        }

        @Override
        public void insert(Admission admission) {
            db.touch("insert:admission");
            // The constraints the schema enforces, so a service bug fails here as it would in PostgreSQL.
            if (findActiveByPatient(admission.patientId()).isPresent()) {
                throw new IllegalStateException("unique violation: one active admission per patient");
            }
            if (findActiveByBed(admission.currentBed()).isPresent()) {
                throw new IllegalStateException("exclusion violation: overlapping stays on one bed");
            }
            db.admissions.put(admission.id(), admission);
        }

        @Override
        public Admission update(Admission admission) {
            db.touch("update:admission");
            Admission stored = lock(admission.id());
            Versioned.requireVersion("admission", admission.id(), admission.version(), stored.version());
            if (admission.isActive()) {
                findActiveByBed(admission.currentBed())
                        .filter(other -> !other.id().equals(admission.id()))
                        .ifPresent(other -> {
                            throw new IllegalStateException("exclusion violation: overlapping stays on one bed");
                        });
            }
            Admission next = admission.withVersion(stored.version() + 1);
            db.admissions.put(next.id(), next);
            return next;
        }

        @Override
        public Admission lock(AdmissionId id) {
            db.touch("lock:admission");
            return Optional.ofNullable(db.admissions.get(id)).orElseThrow(() -> new NotFoundException("admission", id));
        }
    }

    public static final class Procedures implements ProcedureCatalog {
        private final InMemoryStore db;

        public Procedures(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public Optional<ProcedureType> find(ProcedureCode code) {
            db.touch("read:procedureType");
            return Optional.ofNullable(db.procedureTypes.get(code));
        }

        @Override
        public List<ProcedureType> all() {
            db.touch("read:procedureType");
            return List.copyOf(db.procedureTypes.values());
        }

        @Override
        public void insert(ProcedureType type) {
            db.touch("insert:procedureType");
            db.procedureTypes.put(type.code(), type);
        }

        @Override
        public void update(ProcedureType type) {
            db.touch("update:procedureType");
            db.procedureTypes.put(type.code(), type);
        }
    }

    public static final class Orders implements ProcedureOrderRepository {
        private final InMemoryStore db;

        public Orders(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public Optional<ProcedureOrder> findById(ProcedureOrderId id) {
            db.touch("read:procedureOrder");
            return Optional.ofNullable(db.orders.get(id));
        }

        @Override
        public List<ProcedureOrder> findByAdmission(AdmissionId admission) {
            db.touch("read:procedureOrder");
            return db.orders.values().stream()
                    .filter(o -> o.admissionId().equals(admission))
                    .sorted(Comparator.comparing(ProcedureOrder::orderedAt))
                    .toList();
        }

        @Override
        public List<ProcedureOrder> findPendingByAdmissions(Collection<AdmissionId> admissions) {
            db.touch("read:procedureOrder");
            return db.orders.values().stream()
                    .filter(o -> o.isPending() && admissions.contains(o.admissionId()))
                    .toList();
        }

        @Override
        public void insert(ProcedureOrder order) {
            db.touch("insert:procedureOrder");
            db.orders.put(order.id(), order);
        }

        @Override
        public ProcedureOrder update(ProcedureOrder order) {
            db.touch("update:procedureOrder");
            ProcedureOrder stored = Optional.ofNullable(db.orders.get(order.id()))
                    .orElseThrow(() -> new NotFoundException("procedure order", order.id()));
            Versioned.requireVersion("procedure order", order.id(), order.version(), stored.version());
            ProcedureOrder next = order.withVersion(stored.version() + 1);
            db.orders.put(next.id(), next);
            return next;
        }
    }

    public static final class Audit implements AuditLog {
        private final InMemoryStore db;

        public Audit(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public void append(AuditEvent event) {
            db.touch("audit:" + event.action());
            db.audit.add(event);
        }

        @Override
        public List<AuditEvent> forPatient(PatientId patientId) {
            db.touch("read:audit");
            return db.audit.stream()
                    .filter(e -> patientId.equals(e.patientId()))
                    .toList();
        }

        @Override
        public List<AuditEvent> forSubject(String subjectType, String subjectId) {
            db.touch("read:audit");
            return db.audit.stream()
                    .filter(e ->
                            e.subjectType().equals(subjectType) && e.subjectId().equals(subjectId))
                    .toList();
        }
    }

    public static final class Idempotency implements IdempotencyStore {
        private final InMemoryStore db;

        public Idempotency(InMemoryStore db) {
            this.db = db;
        }

        @Override
        public Optional<Outcome> claim(
                StaffId actor, IdempotencyKey key, String operation, String fingerprint, Instant at) {
            db.touch("idempotency:claim");
            String id = actor + "/" + key.value();
            InMemoryStore.Idempotent existing = db.idempotency.get(id);
            if (existing != null) {
                return Optional.of(existing.outcome());
            }
            db.idempotency.put(id, new InMemoryStore.Idempotent(key, actor, new Outcome(operation, fingerprint, null)));
            return Optional.empty();
        }

        @Override
        public void complete(StaffId actor, IdempotencyKey key, UUID resultId) {
            db.touch("idempotency:complete");
            String id = actor + "/" + key.value();
            InMemoryStore.Idempotent claimed = db.idempotency.get(id);
            db.idempotency.put(
                    id,
                    new InMemoryStore.Idempotent(
                            key,
                            actor,
                            new Outcome(
                                    claimed.outcome().operation(),
                                    claimed.outcome().fingerprint(),
                                    resultId)));
        }
    }
}
