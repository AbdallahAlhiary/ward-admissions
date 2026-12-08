package io.github.abdallahalhiary.wardadmissions.admission.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.application.CareAccess;
import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.BedStay;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientSummary;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.shared.application.Directory;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admit, transfer, change the plan, discharge.
 *
 * <p>Each operation is one transaction that takes its locks in the fixed order patient, admission, staff member, bed
 * (see {@code TransactionRunner}), checks the rules against what it read after locking, stores the change and its
 * audit event, and records the idempotency outcome. A partial failure leaves nothing behind.
 */
public final class AdmissionService {

    private final UseCaseSupport support;
    private final AdmissionRepository admissions;
    private final PatientRepository patients;
    private final WardRepository wards;
    private final StaffRepository staff;
    private final ProcedureOrderRepository orders;
    private final CareAccess access;

    public AdmissionService(
            UseCaseSupport support,
            AdmissionRepository admissions,
            PatientRepository patients,
            WardRepository wards,
            StaffRepository staff,
            ProcedureOrderRepository orders) {
        this.support = support;
        this.admissions = admissions;
        this.patients = patients;
        this.wards = wards;
        this.staff = staff;
        this.orders = orders;
        this.access = new CareAccess(admissions);
    }

    public AdmissionId admit(StaffId actorId, IdempotencyKey key, AdmitPatient command) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdmit, "admit patients");
            Checks.start()
                    .notNull(command.patientId(), "patientId")
                    .notNull(command.wardId(), "wardId")
                    .notNull(command.attendingDoctorId(), "attendingDoctorId")
                    .throwIfInvalid();
            return new AdmissionId(support.idempotency().once(actor.id(), key, "admit", command, support.now(), () -> {
                patients.lock(command.patientId());
                admissions.findActiveByPatient(command.patientId()).ifPresent(active -> {
                    throw new BusinessRuleException(
                            BusinessRule.PATIENT_ALREADY_ADMITTED,
                            "the patient is already admitted (admission " + active.id() + ")");
                });
                Ward ward = activeWard(command.wardId());
                StaffMember attending = lockAttending(command.attendingDoctorId());
                Bed bed = command.bedId() == null
                        ? wards.lockAnyFreeBed(ward.id())
                                .orElseThrow(() -> new BusinessRuleException(
                                        BusinessRule.NO_FREE_BED, "ward " + ward.code() + " has no free bed"))
                        : lockFreeBed(command.bedId(), ward);
                Admission admission = Admission.admit(
                        command.patientId(),
                        bed,
                        attending.id(),
                        command.reason(),
                        command.expectedDischargeDate(),
                        actor.id(),
                        support.now(),
                        support.zone());
                admissions.insert(admission);
                support.audit(
                        actor,
                        AuditAction.PATIENT_ADMITTED,
                        "admission",
                        admission.id(),
                        admission.patientId(),
                        Map.of(
                                "ward", ward.code(),
                                "bed", bed.label(),
                                "attendingDoctor", attending.username(),
                                "expectedDischarge",
                                        admission.expectedDischargeDate().toString()));
                return admission.id().value();
            }));
        });
    }

    public void transfer(StaffId actorId, IdempotencyKey key, TransferPatient command) {
        support.execute(actorId, actor -> {
            Checks.start()
                    .notNull(command.admissionId(), "admissionId")
                    .notNull(command.wardId(), "wardId")
                    .throwIfInvalid();
            return support.idempotency().once(actor.id(), key, "transfer", command, support.now(), () -> {
                Admission admission = lockForChange(command.admissionId());
                access.require(actor, admission, ClinicalAccessPolicy::canTransfer, "transfer patients");
                requireVersion(admission, command.expectedVersion());
                admission.requireActive();
                Ward ward = activeWard(command.wardId());
                Bed from = wards.findBed(admission.currentBed()).orElseThrow();
                Bed target = command.bedId() == null
                        ? wards.lockAnyFreeBed(ward.id())
                                .orElseThrow(() -> new BusinessRuleException(
                                        BusinessRule.NO_FREE_BED, "ward " + ward.code() + " has no free bed"))
                        : lockTransferTarget(command.bedId(), ward, admission);
                Admission moved = admissions.update(admission.transferTo(target, command.reason(), support.now()));
                support.audit(
                        actor,
                        AuditAction.PATIENT_TRANSFERRED,
                        "admission",
                        moved.id(),
                        moved.patientId(),
                        Map.of(
                                "fromBed", from.label(),
                                "toWard", ward.code(),
                                "toBed", target.label()));
                return moved.id().value();
            });
        });
    }

    public void changeExpectedDischarge(
            StaffId actorId, AdmissionId admissionId, long expectedVersion, LocalDate newDate) {
        support.execute(actorId, actor -> {
            Admission admission = lockForChange(admissionId);
            access.require(actor, admission, ClinicalAccessPolicy::canDirectCare, "change the care plan");
            requireVersion(admission, expectedVersion);
            LocalDate previous = admission.expectedDischargeDate();
            Admission changed =
                    admissions.update(admission.changeExpectedDischarge(newDate, support.now(), support.zone()));
            support.audit(
                    actor,
                    AuditAction.EXPECTED_DISCHARGE_CHANGED,
                    "admission",
                    admissionId,
                    changed.patientId(),
                    Map.of(
                            "from",
                            previous.toString(),
                            "to",
                            changed.expectedDischargeDate().toString()));
            return null;
        });
    }

    public void changeAttendingDoctor(
            StaffId actorId, AdmissionId admissionId, long expectedVersion, StaffId doctorId) {
        support.execute(actorId, actor -> {
            Admission admission = lockForChange(admissionId);
            access.require(actor, admission, ClinicalAccessPolicy::canDirectCare, "change the care plan");
            requireVersion(admission, expectedVersion);
            StaffMember doctor = lockAttending(doctorId);
            Admission changed = admissions.update(admission.changeAttendingDoctor(doctor.id()));
            support.audit(
                    actor,
                    AuditAction.ATTENDING_DOCTOR_CHANGED,
                    "admission",
                    admissionId,
                    changed.patientId(),
                    Map.of("to", doctor.username()));
            return null;
        });
    }

    /**
     * Discharges the patient and frees the bed in one step. Refused while procedures are pending unless the command
     * asks for them to be cancelled, in which case they are cancelled in the same transaction.
     */
    public void discharge(StaffId actorId, IdempotencyKey key, DischargePatient command) {
        support.execute(actorId, actor -> {
            Checks.start().notNull(command.admissionId(), "admissionId").throwIfInvalid();
            return support.idempotency().once(actor.id(), key, "discharge", command, support.now(), () -> {
                Admission admission = lockForChange(command.admissionId());
                access.require(actor, admission, ClinicalAccessPolicy::canDirectCare, "discharge patients");
                requireVersion(admission, command.expectedVersion());
                admission.requireActive();
                List<ProcedureOrder> pending = orders.findPendingByAdmissions(List.of(admission.id()));
                if (!pending.isEmpty() && !command.cancelPendingProcedures()) {
                    throw new BusinessRuleException(
                            BusinessRule.PENDING_PROCEDURES,
                            pending.size() + " procedure(s) still pending; complete or cancel them first");
                }
                Bed bed = wards.findBed(admission.currentBed()).orElseThrow();
                for (ProcedureOrder order : pending) {
                    orders.update(order.cancel(actor.id(), "Cancelled at discharge", support.now()));
                    support.audit(
                            actor,
                            AuditAction.PROCEDURE_CANCELLED,
                            "procedureOrder",
                            order.id(),
                            order.patientId(),
                            Map.of("code", order.code().value(), "atDischarge", "true"));
                }
                Admission discharged = admissions.update(
                        admission.discharge(command.disposition(), command.note(), actor.id(), support.now()));
                Map<String, String> details = new LinkedHashMap<>();
                details.put("disposition", String.valueOf(command.disposition()));
                details.put("bed", bed.label());
                details.put("proceduresCancelled", String.valueOf(pending.size()));
                support.audit(
                        actor,
                        AuditAction.PATIENT_DISCHARGED,
                        "admission",
                        discharged.id(),
                        discharged.patientId(),
                        details);
                return discharged.id().value();
            });
        });
    }

    /**
     * One admission in full. Allowed to whoever may see the patient's record (ADR 8); each successful read is written
     * to the audit trail as a view of that patient's record.
     */
    public AdmissionDetails details(StaffId actorId, AdmissionId admissionId) {
        return support.execute(actorId, actor -> {
            Admission admission =
                    admissions.findById(admissionId).orElseThrow(() -> new NotFoundException("admission", admissionId));
            access.requirePatientRecord(actor, admission.patientId(), "view patient record");
            Patient patient = patients.findById(admission.patientId()).orElseThrow();
            List<ProcedureOrder> procedures = orders.findByAdmission(admissionId);
            support.audit(
                    actor,
                    AuditAction.PATIENT_RECORD_VIEWED,
                    "admission",
                    admissionId,
                    admission.patientId(),
                    Map.of());
            return new AdmissionDetails(
                    admission, PatientSummary.of(patient), procedures, labels(List.of(admission), procedures));
        });
    }

    /**
     * The active admissions a clinician works with: patients on their wards and patients they attend anywhere,
     * optionally only those on one ward. Administrators have no such list (they see bed counts, not patients).
     */
    public List<AdmissionSummary> activeForMe(StaffId actorId, WardId onlyWard) {
        return support.execute(actorId, actor -> {
            requireRole(actor, s -> s.active() && s.role().isClinical(), "list patients");
            Map<AdmissionId, Admission> found = new LinkedHashMap<>();
            actor.wards().forEach(w -> admissions.findActiveInWard(w).forEach(a -> found.put(a.id(), a)));
            if (actor.isActiveDoctor()) {
                admissions.findActiveAttendedBy(actor.id()).forEach(a -> found.put(a.id(), a));
            }
            List<Admission> visible = found.values().stream()
                    .filter(a -> onlyWard == null || onlyWard.equals(a.currentWard()))
                    .filter(a -> access.canViewPatientRecord(actor, a.patientId()))
                    .sorted(java.util.Comparator.comparing(Admission::admittedAt))
                    .toList();
            Directory.Labels labels = labels(visible, List.of());
            return visible.stream()
                    .map(a -> new AdmissionSummary(
                            a,
                            PatientSummary.of(patients.findById(a.patientId()).orElseThrow()),
                            labels))
                    .toList();
        });
    }

    private Directory.Labels labels(List<Admission> list, List<ProcedureOrder> procedures) {
        List<StaffId> people = new java.util.ArrayList<>();
        list.forEach(a -> {
            people.add(a.attendingDoctorId());
            people.add(a.admittedBy());
            if (a.discharge() != null) {
                people.add(a.discharge().by());
            }
        });
        procedures.forEach(o -> {
            people.add(o.orderedBy());
            people.add(o.closedBy());
        });
        return support.directory()
                .labels(
                        list.stream()
                                .flatMap(a -> a.stays().stream())
                                .map(BedStay::wardId)
                                .toList(),
                        list.stream()
                                .flatMap(a -> a.stays().stream())
                                .map(BedStay::bedId)
                                .toList(),
                        people,
                        procedures.stream().map(ProcedureOrder::code).toList());
    }

    /**
     * Locks the admission. The caller checks access before the version, so someone without access learns nothing
     * about the record (not even that it changed) from the error they get.
     */
    private Admission lockForChange(AdmissionId id) {
        return admissions.lock(id); // NotFoundException if there is no such admission
    }

    private static void requireVersion(Admission admission, long expectedVersion) {
        Versioned.requireVersion("admission", admission.id(), expectedVersion, admission.version());
    }

    private Ward activeWard(WardId id) {
        Ward ward = wards.findWard(id).orElseThrow(() -> new NotFoundException("ward", id));
        if (!ward.active()) {
            throw new BusinessRuleException(BusinessRule.WARD_INACTIVE, "ward " + ward.code() + " is closed");
        }
        return ward;
    }

    private StaffMember lockAttending(StaffId id) {
        StaffMember doctor = staff.findById(id)
                .map(s -> staff.lock(s.id()))
                .orElseThrow(() -> new NotFoundException("staff member", id));
        if (!doctor.isActiveDoctor()) {
            throw new BusinessRuleException(
                    BusinessRule.ATTENDING_MUST_BE_ACTIVE_DOCTOR, "the attending doctor must be an active doctor");
        }
        return doctor;
    }

    private Bed lockFreeBed(BedId id, Ward ward) {
        wards.findBed(id).orElseThrow(() -> new NotFoundException("bed", id));
        Bed bed = wards.lockBed(id);
        if (!bed.wardId().equals(ward.id())) {
            throw new BusinessRuleException(
                    BusinessRule.BED_NOT_IN_WARD, "bed " + bed.label() + " is not on " + ward.code());
        }
        bed.requireInService();
        if (admissions.findActiveByBed(id).isPresent()) {
            throw new BusinessRuleException(BusinessRule.BED_OCCUPIED, "bed " + bed.label() + " is occupied");
        }
        return bed;
    }

    private Bed lockTransferTarget(BedId id, Ward ward, Admission admission) {
        if (id.equals(admission.currentBed())) {
            throw new BusinessRuleException(BusinessRule.TRANSFER_TO_SAME_BED, "the patient is already in this bed");
        }
        return lockFreeBed(id, ward);
    }
}
