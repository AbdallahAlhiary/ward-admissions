package io.github.abdallahalhiary.wardadmissions.audit.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.util.Map;
import java.util.Set;

/**
 * The audit trail for administrators: operations and security (sign-ins, staff, wards, beds, catalogue) in full, and
 * clinical events with the patient-identifying parts removed. Nobody reads patient histories through this.
 */
public final class AuditService {

    /** Subjects that identify a patient or their care. */
    static final Set<String> CLINICAL_SUBJECTS = Set.of("patient", "admission", "procedureOrder");

    private final UseCaseSupport support;
    private final AuditLog audit;

    public AuditService(UseCaseSupport support, AuditLog audit) {
        this.support = support;
        this.audit = audit;
    }

    public AuditPage search(StaffId actorId, AuditQuery query) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "read the audit trail");
            AuditPage page = audit.search(query);
            return new AuditPage(
                    page.items().stream().map(AuditService::forAdministrator).toList(),
                    page.page(),
                    page.size(),
                    page.total());
        });
    }

    static AuditEntry forAdministrator(AuditEntry e) {
        boolean clinical = e.action().isClinical() || CLINICAL_SUBJECTS.contains(e.subjectType());
        if (!clinical) {
            return e;
        }
        return new AuditEntry(
                e.sequence(),
                e.occurredAt(),
                e.actorId(),
                e.actorUsername(),
                e.action(),
                e.subjectType(),
                null,
                Map.of(),
                true);
    }
}
