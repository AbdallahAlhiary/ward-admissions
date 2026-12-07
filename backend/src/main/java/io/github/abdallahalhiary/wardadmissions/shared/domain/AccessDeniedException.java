package io.github.abdallahalhiary.wardadmissions.shared.domain;

import java.util.UUID;

/**
 * The signed-in staff member may not perform this action, or may not see this patient's record. The message names the
 * action only, never the patient, so it is safe to return to the client; the subject is kept separately for the audit
 * trail.
 */
@SuppressWarnings("serial")
public final class AccessDeniedException extends DomainException {

    private final String action;
    private final String subjectType;
    private final String subjectId;
    private final UUID patientId;

    public AccessDeniedException(String action, String subjectType, Object subjectId, UUID patientId) {
        super("ACCESS_DENIED", "not permitted: " + action);
        this.action = action;
        this.subjectType = subjectType;
        this.subjectId = subjectId == null ? null : subjectId.toString();
        this.patientId = patientId;
    }

    public static AccessDeniedException forAction(String action) {
        return new AccessDeniedException(action, null, null, null);
    }

    public String action() {
        return action;
    }

    public String subjectType() {
        return subjectType;
    }

    public String subjectId() {
        return subjectId;
    }

    public UUID patientId() {
        return patientId;
    }
}
