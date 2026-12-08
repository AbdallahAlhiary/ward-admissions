package io.github.abdallahalhiary.wardadmissions.audit.application;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;

/**
 * A filtered, paged view of the audit trail. Every filter is optional; pages are numbered from 0.
 *
 * @param newestFirst sort by write order, newest first (the default) or oldest first
 */
public record AuditQuery(
        AuditAction action, StaffId actor, Instant from, Instant to, int page, int size, boolean newestFirst) {

    public static final int MAX_PAGE_SIZE = 100;

    public AuditQuery {
        Checks checks = Checks.start();
        checks.require(page >= 0 && page <= 10_000, "page", "must be between 0 and 10000");
        checks.require(size >= 1 && size <= MAX_PAGE_SIZE, "size", "must be between 1 and " + MAX_PAGE_SIZE);
        checks.require(from == null || to == null || !to.isBefore(from), "to", "must not be before from");
        checks.throwIfInvalid();
    }
}
