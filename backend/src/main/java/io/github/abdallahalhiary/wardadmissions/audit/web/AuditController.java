package io.github.abdallahalhiary.wardadmissions.audit.web;

import io.github.abdallahalhiary.wardadmissions.audit.application.AuditEntry;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditPage;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditQuery;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditService;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The audit trail for administrators, filtered and paged; clinical events have their subject withheld. */
@RestController
class AuditController {

    private final AuditService audit;

    AuditController(AuditService audit) {
        this.audit = audit;
    }

    @GetMapping("/api/v1/audit")
    AuditPageResponse search(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "desc") String sort) {
        AuditPage result = audit.search(
                me.id(),
                new AuditQuery(
                        action,
                        actorId == null ? null : new StaffId(actorId),
                        from,
                        to,
                        page,
                        size,
                        !sort.equalsIgnoreCase("asc")));
        return new AuditPageResponse(
                result.items().stream().map(AuditEntryResponse::of).toList(),
                result.page(),
                result.size(),
                result.total());
    }

    record AuditPageResponse(List<AuditEntryResponse> items, int page, int size, long total) {}

    record AuditEntryResponse(
            long sequence,
            Instant occurredAt,
            UUID actorId,
            String actor,
            String action,
            String subjectType,
            String subjectId,
            Map<String, String> details,
            boolean redacted) {
        static AuditEntryResponse of(AuditEntry e) {
            return new AuditEntryResponse(
                    e.sequence(),
                    e.occurredAt(),
                    e.actorId(),
                    e.actorUsername(),
                    e.action().name(),
                    e.subjectType(),
                    e.subjectId(),
                    e.details(),
                    e.redacted());
        }
    }
}
