package io.github.abdallahalhiary.wardadmissions.audit.domain;

import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One fact for the audit trail: who did what to which record, and when. Written in the same transaction as the change
 * it describes, so the trail can never show a change that did not happen or miss one that did.
 *
 * <p>Details are short structured values (ids, codes, bed labels, versions). Free-text clinical notes and reasons are
 * deliberately not copied here: the trail should be safe to export for an access review without becoming a second
 * copy of the record. Credentials never pass through the core at all.
 *
 * @param patientId the patient the event concerns, if any, so "who touched this patient's record" is one query
 */
public record AuditEvent(
        UUID id,
        Instant occurredAt,
        StaffId actorId,
        AuditAction action,
        String subjectType,
        String subjectId,
        PatientId patientId,
        Map<String, String> details) {

    private static final Pattern KEY = Pattern.compile("[a-z][a-zA-Z0-9]{0,39}");
    static final int MAX_VALUE_LENGTH = 120;

    public AuditEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(subjectType, "subjectType");
        Objects.requireNonNull(subjectId, "subjectId");
        details.forEach((k, v) -> {
            if (!KEY.matcher(k).matches()) {
                throw new IllegalArgumentException("bad audit detail key: " + k);
            }
            if (v == null || v.length() > MAX_VALUE_LENGTH || v.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("audit detail values are short single-line text: " + k);
            }
        });
        details = java.util.Collections.unmodifiableMap(new TreeMap<>(details));
    }

    public static AuditEvent of(
            Instant at,
            StaffId actor,
            AuditAction action,
            String subjectType,
            Object subjectId,
            PatientId patientId,
            Map<String, String> details) {
        return new AuditEvent(
                UUID.randomUUID(), at, actor, action, subjectType, String.valueOf(subjectId), patientId, details);
    }
}
