package io.github.abdallahalhiary.wardadmissions.audit.application;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * An audit event as an administrator sees it. For events about patients' care the subject and details are withheld:
 * the administrator sees that Dr X admitted someone at 10:02, not whom.
 *
 * @param actorUsername null for events without a signed-in actor (failed sign-ins)
 */
public record AuditEntry(
        long sequence,
        Instant occurredAt,
        UUID actorId,
        String actorUsername,
        AuditAction action,
        String subjectType,
        String subjectId,
        Map<String, String> details,
        boolean redacted) {}
