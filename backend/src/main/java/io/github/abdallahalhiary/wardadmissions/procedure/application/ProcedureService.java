package io.github.abdallahalhiary.wardadmissions.procedure.application;

import io.github.abdallahalhiary.wardadmissions.access.application.CareAccess;
import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureType;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.AccessDeniedException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Procedure orders: doctors order and cancel, nurses (and doctors) carry them out, and nurses work from a worklist of
 * everything pending on their wards. Every change locks the admission first, so an order can never be completed after
 * the discharge that cancelled it, whichever request arrives first.
 */
public final class ProcedureService {

    private final UseCaseSupport support;
    private final ProcedureOrderRepository orders;
    private final ProcedureCatalog catalog;
    private final AdmissionRepository admissions;
    private final PatientRepository patients;
    private final WardRepository wards;
    private final CareAccess access;

    public ProcedureService(
            UseCaseSupport support,
            ProcedureOrderRepository orders,
            ProcedureCatalog catalog,
            AdmissionRepository admissions,
            PatientRepository patients,
            WardRepository wards) {
        this.support = support;
        this.orders = orders;
        this.catalog = catalog;
        this.admissions = admissions;
        this.patients = patients;
        this.wards = wards;
        this.access = new CareAccess(admissions);
    }

    public ProcedureOrderId order(StaffId actorId, IdempotencyKey key, OrderProcedure command) {
        return support.execute(actorId, actor -> {
            Checks.start().notNull(command.admissionId(), "admissionId").throwIfInvalid();
            ProcedureCode code = ProcedureCode.parse(command.code());
            return new ProcedureOrderId(support.idempotency()
                    .once(actor.id(), key, "order-procedure", command, support.now(), () -> {
                        Admission admission = lockAdmission(command.admissionId());
                        access.require(actor, admission, ClinicalAccessPolicy::canDirectCare, "order procedures");
                        ProcedureType type =
                                catalog.find(code).orElseThrow(() -> new NotFoundException("procedure type", code));
                        ProcedureOrder order = ProcedureOrder.place(
                                admission,
                                type,
                                command.priority(),
                                command.dueAt(),
                                command.instructions(),
                                actor.id(),
                                support.now());
                        orders.insert(order);
                        support.audit(
                                actor,
                                AuditAction.PROCEDURE_ORDERED,
                                "procedureOrder",
                                order.id(),
                                order.patientId(),
                                Map.of(
                                        "code",
                                        code.value(),
                                        "priority",
                                        order.priority().name()));
                        return order.id().value();
                    }));
        });
    }

    public void complete(
            StaffId actorId, IdempotencyKey key, ProcedureOrderId orderId, long expectedVersion, String outcomeNote) {
        record Complete(ProcedureOrderId orderId, long expectedVersion, String outcomeNote) {}
        support.execute(
                actorId,
                actor -> support.idempotency()
                        .once(
                                actor.id(),
                                key,
                                "complete-procedure",
                                new Complete(orderId, expectedVersion, outcomeNote),
                                support.now(),
                                () -> {
                                    ProcedureOrder order = lockOrder(orderId);
                                    Admission admission = admissions.lock(order.admissionId());
                                    access.require(
                                            actor,
                                            admission,
                                            ClinicalAccessPolicy::canPerformProcedures,
                                            "record procedures");
                                    requireVersion(order, expectedVersion);
                                    admission.requireActive();
                                    ProcedureOrder done =
                                            orders.update(order.complete(actor.id(), outcomeNote, support.now()));
                                    support.audit(
                                            actor,
                                            AuditAction.PROCEDURE_COMPLETED,
                                            "procedureOrder",
                                            orderId,
                                            done.patientId(),
                                            Map.of("code", done.code().value()));
                                    return orderId.value();
                                }));
    }

    public void cancel(
            StaffId actorId, IdempotencyKey key, ProcedureOrderId orderId, long expectedVersion, String reason) {
        record Cancel(ProcedureOrderId orderId, long expectedVersion, String reason) {}
        support.execute(
                actorId,
                actor -> support.idempotency()
                        .once(
                                actor.id(),
                                key,
                                "cancel-procedure",
                                new Cancel(orderId, expectedVersion, reason),
                                support.now(),
                                () -> {
                                    ProcedureOrder order = lockOrder(orderId);
                                    Admission admission = admissions.lock(order.admissionId());
                                    access.require(
                                            actor, admission, ClinicalAccessPolicy::canDirectCare, "cancel procedures");
                                    requireVersion(order, expectedVersion);
                                    admission.requireActive();
                                    ProcedureOrder cancelled =
                                            orders.update(order.cancel(actor.id(), reason, support.now()));
                                    support.audit(
                                            actor,
                                            AuditAction.PROCEDURE_CANCELLED,
                                            "procedureOrder",
                                            orderId,
                                            cancelled.patientId(),
                                            Map.of("code", cancelled.code().value()));
                                    return orderId.value();
                                }));
    }

    /**
     * Pending procedures for patients currently on the caller's wards: STAT first, then URGENT, then ROUTINE; within a
     * priority, earliest due first.
     */
    public List<WorklistItem> worklist(StaffId actorId) {
        return support.execute(actorId, actor -> {
            requireClinical(actor);
            Instant now = support.now();
            Map<String, String> names = catalog.all().stream()
                    .collect(Collectors.toMap(t -> t.code().value(), ProcedureType::name));
            List<Admission> active = actor.wards().stream()
                    .flatMap(w -> admissions.findActiveInWard(w).stream())
                    .toList();
            Map<AdmissionId, Admission> byId =
                    active.stream().collect(Collectors.toMap(Admission::id, Function.identity()));
            Map<WardId, String> wardCodes = actor.wards().stream()
                    .map(wards::findWard)
                    .flatMap(java.util.Optional::stream)
                    .collect(Collectors.toMap(Ward::id, Ward::code));
            return orders.findPendingByAdmissions(byId.keySet()).stream()
                    .sorted(Comparator.comparing(ProcedureOrder::priority)
                            .thenComparing(ProcedureOrder::dueAt)
                            .thenComparing(ProcedureOrder::orderedAt))
                    .map(order -> {
                        Admission admission = byId.get(order.admissionId());
                        Patient patient =
                                patients.findById(admission.patientId()).orElseThrow();
                        String bed = wards.findBed(admission.currentBed())
                                .map(b -> b.label())
                                .orElse("?");
                        return new WorklistItem(
                                order.id(),
                                order.version(),
                                wardCodes.get(admission.currentWard()),
                                bed,
                                patient.displayName(),
                                patient.hospitalNumber().value(),
                                order.code().value(),
                                names.getOrDefault(
                                        order.code().value(), order.code().value()),
                                order.priority(),
                                order.dueAt(),
                                order.isOverdue(now),
                                order.instructions());
                    })
                    .toList();
        });
    }

    private Admission lockAdmission(AdmissionId id) {
        admissions.findById(id).orElseThrow(() -> new NotFoundException("admission", id));
        return admissions.lock(id);
    }

    /**
     * Finds the order, then locks its admission and re-reads the order under that lock, so the version check and the
     * rules see the state that the write will replace.
     */
    private ProcedureOrder lockOrder(ProcedureOrderId id) {
        ProcedureOrder order = orders.findById(id).orElseThrow(() -> new NotFoundException("procedure order", id));
        admissions.lock(order.admissionId());
        return orders.findById(id).orElseThrow();
    }

    /** Checked after access, so the version of a record the caller may not see is never revealed. */
    private static void requireVersion(ProcedureOrder order, long expectedVersion) {
        Versioned.requireVersion("procedure order", order.id(), expectedVersion, order.version());
    }

    private static void requireClinical(StaffMember actor) {
        if (!actor.role().isClinical()) {
            throw AccessDeniedException.forAction("view the worklist");
        }
    }
}
