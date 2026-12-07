package io.github.abdallahalhiary.wardadmissions.support;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionService;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientService;
import io.github.abdallahalhiary.wardadmissions.patient.application.RegisterPatient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalogService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureService;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.support.memory.InMemoryRepositories;
import io.github.abdallahalhiary.wardadmissions.support.memory.InMemoryStore;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardAdministrationService;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.RoomId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A small fictional hospital wired from the real services over the in-memory store: two wards (MED with 4 beds, SURG
 * with 2), an administrator, two doctors, two nurses (one per ward) and a short procedure catalogue. Every service
 * call goes through the same code paths production will use.
 */
public final class Hospital {

    public static final Instant START = Instant.parse("2026-03-02T07:30:00Z"); // 10:30 in Amman

    public final MutableClock clock = new MutableClock(START);
    public final InMemoryStore store = new InMemoryStore();

    public final InMemoryRepositories.Patients patientRepo = new InMemoryRepositories.Patients(store);
    public final InMemoryRepositories.StaffMembers staffRepo = new InMemoryRepositories.StaffMembers(store);
    public final InMemoryRepositories.Wards wardRepo = new InMemoryRepositories.Wards(store);
    public final InMemoryRepositories.Admissions admissionRepo = new InMemoryRepositories.Admissions(store);
    public final InMemoryRepositories.Procedures catalogRepo = new InMemoryRepositories.Procedures(store);
    public final InMemoryRepositories.Orders orderRepo = new InMemoryRepositories.Orders(store);

    public final UseCaseSupport support = new UseCaseSupport(
            clock,
            store,
            staffRepo,
            new InMemoryRepositories.Audit(store),
            new InMemoryRepositories.Idempotency(store));

    public final PatientService patients = new PatientService(support, patientRepo, admissionRepo, orderRepo);
    public final AdmissionService admissions =
            new AdmissionService(support, admissionRepo, patientRepo, wardRepo, staffRepo, orderRepo);
    public final WardAdministrationService wards =
            new WardAdministrationService(support, wardRepo, admissionRepo, patientRepo);
    public final StaffAdministrationService staffAdmin =
            new StaffAdministrationService(support, staffRepo, wardRepo, admissionRepo);
    public final ProcedureCatalogService catalog = new ProcedureCatalogService(support, catalogRepo);
    public final ProcedureService procedures =
            new ProcedureService(support, orderRepo, catalogRepo, admissionRepo, patientRepo, wardRepo);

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
        StaffMember bootstrapAdmin = StaffMember.create("admin", "Site Administrator", Role.ADMIN);
        store.run(() -> staffRepo.insert(bootstrapAdmin)); // the seeding command does this in production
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

    public Admission admission(AdmissionId id) {
        return store.read(() -> admissionRepo.findById(id).orElseThrow());
    }

    public Bed bed(BedId id) {
        return store.read(() -> wardRepo.findBed(id).orElseThrow());
    }

    public ProcedureOrder order(ProcedureOrderId id) {
        return store.read(() -> orderRepo.findById(id).orElseThrow());
    }

    public StaffMember staff(StaffId id) {
        return store.read(() -> staffRepo.findById(id).orElseThrow());
    }

    public List<AuditEvent> audit(AuditAction action) {
        return store.auditTrail().stream().filter(e -> e.action() == action).toList();
    }

    public Set<BedId> occupiedBeds() {
        return store.read(() -> Set.copyOf(store.read(() -> admissionRepoActiveBeds())));
    }

    private List<BedId> admissionRepoActiveBeds() {
        List<BedId> beds = new ArrayList<>();
        for (WardId w : List.of(med, surg)) {
            admissionRepo.findActiveInWard(w).forEach(a -> beds.add(a.currentBed()));
        }
        return beds;
    }
}
