package io.github.abdallahalhiary.wardadmissions.procedure.web;

import static io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.IDEMPOTENCY_KEY;
import static io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.idempotencyKey;

import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalogService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.WorklistItem;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Procedure orders (complete, cancel), the nurses' worklist, and the procedure catalogue. */
@RestController
class ProcedureController {

    private final ProcedureService procedures;
    private final ProcedureCatalogService catalog;

    ProcedureController(ProcedureService procedures, ProcedureCatalogService catalog) {
        this.procedures = procedures;
        this.catalog = catalog;
    }

    @PostMapping("/api/v1/procedure-orders/{id}/complete")
    ResponseEntity<Void> complete(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable UUID id,
            @Valid @RequestBody CompleteRequest body) {
        procedures.complete(
                me.id(), idempotencyKey(key), new ProcedureOrderId(id), body.expectedVersion(), body.outcomeNote());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/procedure-orders/{id}/cancel")
    ResponseEntity<Void> cancel(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable UUID id,
            @Valid @RequestBody CancelRequest body) {
        procedures.cancel(
                me.id(), idempotencyKey(key), new ProcedureOrderId(id), body.expectedVersion(), body.reason());
        return ResponseEntity.noContent().build();
    }

    /** Pending procedures on my wards: STAT first, then URGENT, then ROUTINE, earliest due first. */
    @GetMapping("/api/v1/worklist")
    List<WorklistResponse> worklist(@AuthenticationPrincipal StaffPrincipal me) {
        return procedures.worklist(me.id()).stream().map(WorklistResponse::of).toList();
    }

    @GetMapping("/api/v1/procedure-types")
    List<ProcedureTypeResponse> catalogue(@AuthenticationPrincipal StaffPrincipal me) {
        return catalog.list(me.id()).stream()
                .map(t -> new ProcedureTypeResponse(t.code().value(), t.name(), t.active()))
                .toList();
    }

    @PostMapping("/api/v1/procedure-types")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<CodeResponse> define(
            @AuthenticationPrincipal StaffPrincipal me, @Valid @RequestBody DefineTypeRequest body) {
        ProcedureCode code = catalog.define(me.id(), body.code(), body.name());
        return ResponseEntity.created(java.net.URI.create("/api/v1/procedure-types/" + code.value()))
                .body(new CodeResponse(code.value()));
    }

    @PostMapping("/api/v1/procedure-types/{code}/retire")
    ResponseEntity<Void> retire(@AuthenticationPrincipal StaffPrincipal me, @PathVariable String code) {
        catalog.retire(me.id(), ProcedureCode.parse(code));
        return ResponseEntity.noContent().build();
    }

    record CompleteRequest(
            @NotNull Long expectedVersion, @Size(max = 4000) String outcomeNote) {}

    record CancelRequest(
            @NotNull Long expectedVersion, @Size(max = 4000) String reason) {}

    record DefineTypeRequest(
            @NotNull @Size(max = 24) String code,
            @NotNull @Size(max = 200) String name) {}

    record ProcedureTypeResponse(String code, String name, boolean active) {}

    record CodeResponse(String code) {}

    record WorklistResponse(
            UUID orderId,
            long version,
            String ward,
            String bed,
            String patientName,
            String hospitalNumber,
            String code,
            String procedure,
            String priority,
            Instant dueAt,
            boolean overdue,
            @Nullable String instructions) {

        static WorklistResponse of(WorklistItem i) {
            return new WorklistResponse(
                    i.orderId().value(),
                    i.orderVersion(),
                    i.wardCode(),
                    i.bedLabel(),
                    i.patientName(),
                    i.hospitalNumber(),
                    i.procedureCode(),
                    i.procedureName(),
                    i.priority().name(),
                    i.dueAt(),
                    i.overdue(),
                    i.instructions());
        }
    }
}
