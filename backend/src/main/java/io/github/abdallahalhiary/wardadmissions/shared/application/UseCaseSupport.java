package io.github.abdallahalhiary.wardadmissions.shared.application;

import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.AccessDeniedException;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * What every use case needs: the clock, a transaction, the acting staff member, the audit trail and idempotency.
 *
 * <p>{@link #execute} loads the acting staff member inside the transaction from the id the session holds, never from
 * anything the client sent, and refuses deactivated accounts. If the work throws {@link AccessDeniedException}, the
 * transaction rolls back and the refusal is written to the audit trail in a transaction of its own, so denied attempts
 * are recorded even though nothing else is.
 */
public final class UseCaseSupport {

    private final Clock clock;
    private final TransactionRunner transactions;
    private final StaffRepository staff;
    private final AuditLog audit;
    private final Idempotency idempotency;
    private final Directory directory;

    public UseCaseSupport(
            Clock clock,
            TransactionRunner transactions,
            StaffRepository staff,
            AuditLog audit,
            IdempotencyStore idempotencyStore,
            Directory directory) {
        this.clock = clock;
        this.transactions = transactions;
        this.staff = staff;
        this.audit = audit;
        this.idempotency = new Idempotency(idempotencyStore);
        this.directory = directory;
    }

    public Directory directory() {
        return directory;
    }

    public <T> T execute(StaffId actorId, Function<StaffMember, T> work) {
        try {
            return transactions.inTransaction(() -> work.apply(actingStaff(actorId)));
        } catch (AccessDeniedException denied) {
            recordDenial(actorId, denied);
            throw denied;
        }
    }

    /** A transaction without an acting staff member: sign-in, before anyone is known. */
    public <T> T inTransaction(java.util.function.Supplier<T> work) {
        return transactions.inTransaction(work);
    }

    public Instant now() {
        return clock.instant();
    }

    public ZoneId zone() {
        return clock.getZone();
    }

    public Idempotency idempotency() {
        return idempotency;
    }

    public void audit(
            StaffMember actor,
            AuditAction action,
            String subjectType,
            Object subjectId,
            PatientId patientId,
            Map<String, String> details) {
        audit.append(AuditEvent.of(now(), actor.id(), action, subjectType, subjectId, patientId, details));
    }

    /** For events whose actor is not a loaded staff member: failed sign-ins use {@link StaffId#ANONYMOUS}. */
    public void audit(
            StaffId actorId,
            AuditAction action,
            String subjectType,
            Object subjectId,
            PatientId patientId,
            Map<String, String> details) {
        audit.append(AuditEvent.of(now(), actorId, action, subjectType, subjectId, patientId, details));
    }

    private StaffMember actingStaff(StaffId actorId) {
        StaffMember member = staff.findById(actorId).orElseThrow(() -> AccessDeniedException.forAction("sign in"));
        if (!member.active()) {
            throw AccessDeniedException.forAction("sign in");
        }
        return member;
    }

    private void recordDenial(StaffId actorId, AccessDeniedException denied) {
        Map<String, String> details = new HashMap<>();
        details.put("action", truncate(denied.action()));
        transactions.run(() -> audit.append(AuditEvent.of(
                now(),
                actorId,
                AuditAction.ACCESS_DENIED,
                denied.subjectType() == null ? "none" : denied.subjectType(),
                denied.subjectId() == null ? "none" : denied.subjectId(),
                denied.patientId() == null ? null : new PatientId(denied.patientId()),
                details)));
    }

    private static String truncate(String text) {
        return text.length() <= 120 ? text : text.substring(0, 120);
    }
}
