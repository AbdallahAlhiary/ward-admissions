package io.github.abdallahalhiary.wardadmissions.procedure.domain;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A procedure ordered for an admitted patient, and what became of it. Smart Care stored a "done" flag that could be
 * set twice, and after the patient had left; here an order moves from PENDING to exactly one final state, records who
 * moved it and when, and the service only allows that while the admission is active.
 */
public record ProcedureOrder(
        ProcedureOrderId id,
        AdmissionId admissionId,
        PatientId patientId,
        ProcedureCode code,
        Priority priority,
        String instructions,
        Instant dueAt,
        StaffId orderedBy,
        Instant orderedAt,
        OrderStatus status,
        StaffId closedBy,
        Instant closedAt,
        String closingNote,
        long version)
        implements Versioned {

    /** How far in the past a due time may be given, to allow for a form that sat open for a few minutes. */
    static final Duration DUE_TIME_TOLERANCE = Duration.ofMinutes(15);

    static final Duration LONGEST_LEAD_TIME = Duration.ofDays(30);

    public ProcedureOrder {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(admissionId, "admissionId");
        Objects.requireNonNull(patientId, "patientId");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(dueAt, "dueAt");
        Objects.requireNonNull(orderedBy, "orderedBy");
        Objects.requireNonNull(orderedAt, "orderedAt");
        Objects.requireNonNull(status, "status");
        boolean closed = status != OrderStatus.PENDING;
        if (closed != (closedBy != null) || closed != (closedAt != null)) {
            throw new IllegalArgumentException("closing details are present exactly when the order is closed");
        }
        if (status == OrderStatus.CANCELLED && closingNote == null) {
            throw new IllegalArgumentException("a cancelled order records why");
        }
    }

    public static ProcedureOrder place(
            Admission admission,
            ProcedureType type,
            Priority priority,
            Instant dueAt,
            String instructions,
            StaffId orderedBy,
            Instant now) {
        admission.requireActive();
        type.requireActive();
        Checks checks = Checks.start();
        checks.notNull(priority, "priority");
        Instant due = dueAt == null ? now : dueAt;
        checks.require(!due.isBefore(now.minus(DUE_TIME_TOLERANCE)), "dueAt", "must not be in the past");
        checks.require(!due.isAfter(now.plus(LONGEST_LEAD_TIME)), "dueAt", "must be within 30 days");
        String cleanInstructions = checks.optionalText("instructions", instructions, 1000);
        checks.throwIfInvalid();
        return new ProcedureOrder(
                ProcedureOrderId.random(),
                admission.id(),
                admission.patientId(),
                type.code(),
                priority,
                cleanInstructions,
                due.isBefore(now) ? now : due,
                orderedBy,
                now,
                OrderStatus.PENDING,
                null,
                null,
                null,
                0);
    }

    public ProcedureOrder complete(StaffId by, String outcomeNote, Instant now) {
        requirePending();
        Checks checks = Checks.start();
        String note = checks.optionalText("outcomeNote", outcomeNote, 2000);
        checks.throwIfInvalid();
        return close(OrderStatus.COMPLETED, by, now, note);
    }

    public ProcedureOrder cancel(StaffId by, String reason, Instant now) {
        requirePending();
        Checks checks = Checks.start();
        String cleanReason = checks.text("reason", reason, 300);
        checks.throwIfInvalid();
        return close(OrderStatus.CANCELLED, by, now, cleanReason);
    }

    public boolean isPending() {
        return status == OrderStatus.PENDING;
    }

    public boolean isOverdue(Instant now) {
        return isPending() && dueAt.isBefore(now);
    }

    public ProcedureOrder withVersion(long newVersion) {
        return new ProcedureOrder(
                id,
                admissionId,
                patientId,
                code,
                priority,
                instructions,
                dueAt,
                orderedBy,
                orderedAt,
                status,
                closedBy,
                closedAt,
                closingNote,
                newVersion);
    }

    private void requirePending() {
        if (!isPending()) {
            throw new BusinessRuleException(
                    BusinessRule.PROCEDURE_NOT_PENDING,
                    "order " + id + " is already " + status.name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    private ProcedureOrder close(OrderStatus newStatus, StaffId by, Instant at, String note) {
        Objects.requireNonNull(by, "by");
        return new ProcedureOrder(
                id,
                admissionId,
                patientId,
                code,
                priority,
                instructions,
                dueAt,
                orderedBy,
                orderedAt,
                newStatus,
                by,
                at.isBefore(orderedAt) ? orderedAt : at,
                note,
                version);
    }
}
