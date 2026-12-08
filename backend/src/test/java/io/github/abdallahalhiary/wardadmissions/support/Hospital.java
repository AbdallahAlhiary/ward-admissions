package io.github.abdallahalhiary.wardadmissions.support;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionService;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.infrastructure.JdbcAdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.audit.infrastructure.JdbcAuditLog;
import io.github.abdallahalhiary.wardadmissions.auth.application.AuthenticationService;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialPorts;
import io.github.abdallahalhiary.wardadmissions.auth.application.LoginLimits;
import io.github.abdallahalhiary.wardadmissions.auth.application.PasswordHasher;
import io.github.abdallahalhiary.wardadmissions.auth.infrastructure.JdbcCredentialStore;
import io.github.abdallahalhiary.wardadmissions.auth.infrastructure.JdbcLoginThrottle;
import io.github.abdallahalhiary.wardadmissions.auth.infrastructure.JdbcSessionTerminator;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientService;
import io.github.abdallahalhiary.wardadmissions.patient.application.RegisterPatient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.patient.infrastructure.JdbcPatientRepository;
import io.github.abdallahalhiary.wardadmissions.platform.persistence.SpringTransactionRunner;
import io.github.abdallahalhiary.wardadmissions.platform.security.BcryptPasswordHasher;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalog;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalogService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureService;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.procedure.infrastructure.JdbcProcedureCatalog;
import io.github.abdallahalhiary.wardadmissions.procedure.infrastructure.JdbcProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyStore;
import io.github.abdallahalhiary.wardadmissions.shared.application.TransactionRunner;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.infrastructure.JdbcDirectory;
import io.github.abdallahalhiary.wardadmissions.shared.infrastructure.JdbcIdempotencyStore;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.staff.infrastructure.JdbcStaffRepository;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardAdministrationService;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import io.github.abdallahalhiary.wardadmissions.ward.infrastructure.JdbcWardRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

/**
 * A small fictional hospital wired from the real services over the real PostgreSQL adapters: two wards (MED with 4
 * beds, SURG with 2), an administrator, two doctors, two nurses (one per ward) and a short procedure catalogue. Every
 * service call runs the production code path, in a real transaction, against the shared test database (reset for each
 * fixture), connected as the least-privilege application role.
 */
public final class Hospital {

    /** One hasher for all fixtures: creating it hashes a random secret, which is deliberately slow. */
    public static final PasswordHasher HASHER =
            new BcryptPasswordHasher(PasswordEncoderFactories.createDelegatingPasswordEncoder());

    public static final Instant START = Instant.parse("2026-03-02T07:30:00Z"); // 10:30 in Amman

    public final TestDatabase database = TestDatabase.get();
    public final MutableClock clock;
    public final Faults faults = new Faults();
    public final TransactionRunner transactions;
    private final JdbcClient jdbc;

    public final PatientRepository patientRepo;
    public final StaffRepository staffRepo;
    public final WardRepository wardRepo;
    public final AdmissionRepository admissionRepo;
    public final ProcedureCatalog catalogRepo;
    public final ProcedureOrderRepository orderRepo;
    public final AuditLog auditLog;

    public final UseCaseSupport support;
    public final PatientService patients;
    public final AdmissionService admissions;
    public final WardAdministrationService wards;
    public final StaffAdministrationService staffAdmin;
    public final ProcedureCatalogService catalog;
    public final ProcedureService procedures;
    public final AuthenticationService auth;
    public final CredentialPorts credentialPorts;

    public final StaffId admin;
    public final StaffId drHaddad;
    public final StaffId drNasser;
    public final StaffId nurseMed;
    public final StaffId nurseSurg;
    public final WardId med;
    public final WardId surg;
    public final List<BedId> medBeds = new ArrayList<>();
    public final List<BedId> surgBeds = new ArrayList<>();

    public Hospital() {
        this(4, 2);
    }

    public Hospital(int medBedCount, int surgBedCount) {
        this(medBedCount, surgBedCount, START, MutableClock.HOSPITAL_ZONE);
    }

    public Hospital(int medBedCount, int surgBedCount, Instant start, ZoneId zone) {
        this(medBedCount, surgBedCount, start, zone, TestDatabase.get().appDataSource());
    }

    /** With a specific pool, for example one sized like production for load measurements. */
    public Hospital(int medBedCount, int surgBedCount, Instant start, ZoneId zone, DataSource dataSource) {
        database.reset();
        clock = new MutableClock(start, zone);
        jdbc = JdbcClient.create(dataSource);
        transactions = new SpringTransactionRunner(new DataSourceTransactionManager(dataSource));
        patientRepo = faults.wrap(PatientRepository.class, new JdbcPatientRepository(jdbc), "patient");
        staffRepo = faults.wrap(StaffRepository.class, new JdbcStaffRepository(jdbc), "staff");
        wardRepo = faults.wrap(WardRepository.class, new JdbcWardRepository(jdbc), "ward");
        admissionRepo = faults.wrap(AdmissionRepository.class, new JdbcAdmissionRepository(jdbc), "admission");
        catalogRepo = faults.wrap(ProcedureCatalog.class, new JdbcProcedureCatalog(jdbc), "procedureType");
        orderRepo =
                faults.wrap(ProcedureOrderRepository.class, new JdbcProcedureOrderRepository(jdbc), "procedureOrder");
        auditLog = faults.wrap(AuditLog.class, new JdbcAuditLog(jdbc), "audit");
        IdempotencyStore idempotency =
                faults.wrap(IdempotencyStore.class, new JdbcIdempotencyStore(jdbc), "idempotency");

        support = new UseCaseSupport(clock, transactions, staffRepo, auditLog, idempotency, new JdbcDirectory(jdbc));
        patients = new PatientService(support, patientRepo, admissionRepo, orderRepo);
        admissions = new AdmissionService(support, admissionRepo, patientRepo, wardRepo, staffRepo, orderRepo);
        wards = new WardAdministrationService(support, wardRepo, admissionRepo, patientRepo);
        credentialPorts = new CredentialPorts(
                new JdbcCredentialStore(jdbc), HASHER, new JdbcSessionTerminator(jdbc), new JdbcLoginThrottle(jdbc));
        auth = new AuthenticationService(
                support,
                credentialPorts.credentials(),
                credentialPorts.hasher(),
                credentialPorts.throttle(),
                credentialPorts.sessions(),
                LoginLimits.DEFAULT,
                wardRepo);
        staffAdmin = new StaffAdministrationService(support, staffRepo, wardRepo, admissionRepo, credentialPorts);
        catalog = new ProcedureCatalogService(support, catalogRepo);
        procedures = new ProcedureService(support, orderRepo, catalogRepo, admissionRepo, patientRepo, wardRepo);

        StaffMember bootstrapAdmin = StaffMember.create("admin", "Site Administrator", Role.ADMIN);
        transactions.run(() -> staffRepo.insert(bootstrapAdmin)); // the seeding command does this in production
        admin = bootstrapAdmin.id();

        med = wards.createWard(admin, "MED", "General Medicine");
        surg = wards.createWard(admin, "SURG", "Surgery");
        addBeds(med, "M", medBedCount, medBeds);
        addBeds(surg, "S", surgBedCount, surgBeds);

        drHaddad = staffAdmin.create(admin, "r.haddad", "Dr Rana Haddad", Role.DOCTOR);
        drNasser = staffAdmin.create(admin, "o.nasser", "Dr Omar Nasser", Role.DOCTOR);
        nurseMed = staffAdmin.create(admin, "l.saleh", "Layla Saleh", Role.NURSE);
        nurseSurg = staffAdmin.create(admin, "k.odeh", "Karim Odeh", Role.NURSE);
        staffAdmin.assignToWard(admin, drHaddad, 0, med);
        staffAdmin.assignToWard(admin, nurseMed, 0, med);
        staffAdmin.assignToWard(admin, nurseSurg, 0, surg);

        catalog.define(admin, "BLOOD-CBC", "Full blood count");
        catalog.define(admin, "XRAY-CHEST", "Chest X-ray");
        catalog.define(admin, "OBS-4H", "Observations every 4 hours");
    }

    private void addBeds(WardId ward, String prefix, int count, List<BedId> into) {
        int perRoom = 2;
        RoomId room = null;
        for (int i = 0; i < count; i++) {
            if (i % perRoom == 0) {
                room = wards.addRoom(admin, ward, "Room " + (i / perRoom + 1));
            }
            into.add(wards.addBed(admin, room, prefix + "-" + (i + 1)));
        }
    }

    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), clock.getZone());
    }

    public PatientId registerPatient(String given, String family) {
        return registerPatient(given, family, LocalDate.of(1980, 5, 17));
    }

    public PatientId registerPatient(String given, String family, LocalDate born) {
        return patients.register(
                nurseMed, IdempotencyKey.random(), new RegisterPatient(given, family, born, Sex.FEMALE, null, false));
    }

    /** Admits to a specific MED bed under Dr Haddad, expected to leave in 5 days. */
    public AdmissionId admitToMed(PatientId patient, int bedIndex) {
        return admissions.admit(
                drHaddad,
                IdempotencyKey.random(),
                new AdmitPatient(
                        patient,
                        med,
                        medBeds.get(bedIndex),
                        drHaddad,
                        "Community-acquired pneumonia",
                        today().plusDays(5)));
    }

    /** Reads committed data for assertions, in a transaction of its own, outside any service. */
    public <T> T read(Supplier<T> query) {
        return transactions.inTransaction(query);
    }

    /** Makes the named operation fail part-way through the transaction (see {@link Faults}). */
    public void failWhen(Predicate<String> operation) {
        faults.failWhen(operation);
    }

    public List<AuditEvent> auditTrail() {
        return database.auditTrail();
    }

    public Admission admission(AdmissionId id) {
        return read(() -> admissionRepo.findById(id).orElseThrow());
    }

    public Bed bed(BedId id) {
        return read(() -> wardRepo.findBed(id).orElseThrow());
    }

    public ProcedureOrder order(ProcedureOrderId id) {
        return read(() -> orderRepo.findById(id).orElseThrow());
    }

    public StaffMember staff(StaffId id) {
        return read(() -> staffRepo.findById(id).orElseThrow());
    }

    public List<AuditEvent> audit(AuditAction action) {
        return auditTrail().stream().filter(e -> e.action() == action).toList();
    }

    public Set<BedId> occupiedBeds() {
        return read(() -> Set.copyOf(admissionRepoActiveBeds()));
    }

    private List<BedId> admissionRepoActiveBeds() {
        List<BedId> beds = new ArrayList<>();
        for (WardId w : List.of(med, surg)) {
            admissionRepo.findActiveInWard(w).forEach(a -> beds.add(a.currentBed()));
        }
        return beds;
    }
}
