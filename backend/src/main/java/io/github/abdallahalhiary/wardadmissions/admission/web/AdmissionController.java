package io.github.abdallahalhiary.wardadmissions.admission.web;

import static io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.IDEMPOTENCY_KEY;
import static io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.idempotencyKey;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionDetails;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionService;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionSummary;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.TransferPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.admission.web.ClinicalViews.AdmissionView;
import io.github.abdallahalhiary.wardadmissions.admission.web.ClinicalViews.ProcedureView;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests;
import io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.Created;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureService;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admissions: admit, list my patients, details, transfer, change the plan, discharge, order procedures. Every rule
 * (who may, which bed, which version) is checked by the services; this class only translates HTTP.
 */
@RestController
@RequestMapping("/api/v1/admissions")
class AdmissionController {

    private static final String PATH = "/api/v1/admissions";

    private final AdmissionService admissions;
    private final ProcedureService procedures;

    AdmissionController(AdmissionService admissions, ProcedureService procedures) {
        this.admissions = admissions;
        this.procedures = procedures;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Created> admit(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @Valid @RequestBody AdmitRequest body) {
        AdmissionId id = admissions.admit(
                me.id(),
                idempotencyKey(key),
                new AdmitPatient(
                        body.patientId() == null ? null : new PatientId(body.patientId()),
                        body.wardId() == null ? null : new WardId(body.wardId()),
                        body.bedId() == null ? null : new BedId(body.bedId()),
                        body.attendingDoctorId() == null ? null : new StaffId(body.attendingDoctorId()),
                        body.reason(),
                        body.expectedDischargeDate()));
        return ApiRequests.created(PATH, id.value());
    }

    /** Active admissions on my wards and those I attend; {@code wardId} narrows to one ward. */
    @GetMapping
    List<AdmissionListItem> mine(
            @AuthenticationPrincipal StaffPrincipal me, @RequestParam(required = false) UUID wardId) {
        return admissions.activeForMe(me.id(), wardId == null ? null : new WardId(wardId)).stream()
                .map(AdmissionListItem::of)
                .toList();
    }

    @GetMapping("/{id}")
    AdmissionDetailsResponse details(@AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id) {
        AdmissionDetails d = admissions.details(me.id(), new AdmissionId(id));
        return new AdmissionDetailsResponse(
                AdmissionView.of(d.admission(), d.labels()),
                d.patient().id().value(),
                d.patient().hospitalNumber(),
                d.patient().givenName() + " " + d.patient().familyName(),
                d.patient().dateOfBirth(),
                d.procedures().stream()
                        .map(o -> ProcedureView.of(o, d.labels()))
                        .toList());
    }

    @PostMapping("/{id}/transfer")
    ResponseEntity<Void> transfer(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable UUID id,
            @Valid @RequestBody TransferRequest body) {
        admissions.transfer(
                me.id(),
                idempotencyKey(key),
                new TransferPatient(
                        new AdmissionId(id),
                        body.expectedVersion(),
                        body.wardId() == null ? null : new WardId(body.wardId()),
                        body.bedId() == null ? null : new BedId(body.bedId()),
                        body.reason()));
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/expected-discharge")
    ResponseEntity<Void> expectedDischarge(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @Valid @RequestBody ExpectedDischargeRequest body) {
        admissions.changeExpectedDischarge(me.id(), new AdmissionId(id), body.expectedVersion(), body.date());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/attending-doctor")
    ResponseEntity<Void> attendingDoctor(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @Valid @RequestBody AttendingDoctorRequest body) {
        admissions.changeAttendingDoctor(
                me.id(), new AdmissionId(id), body.expectedVersion(), new StaffId(body.doctorId()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/discharge")
    ResponseEntity<Void> discharge(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable UUID id,
            @Valid @RequestBody DischargeRequest body) {
        admissions.discharge(
                me.id(),
                idempotencyKey(key),
                new DischargePatient(
                        new AdmissionId(id),
                        body.expectedVersion(),
                        body.disposition(),
                        body.note(),
                        Boolean.TRUE.equals(body.cancelPendingProcedures())));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/procedure-orders")
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<Created> orderProcedure(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @PathVariable UUID id,
            @Valid @RequestBody OrderProcedureRequest body) {
        UUID order = procedures
                .order(
                        me.id(),
                        idempotencyKey(key),
                        new OrderProcedure(
                                new AdmissionId(id), body.code(), body.priority(), body.dueAt(), body.instructions()))
                .value();
        return ApiRequests.created("/api/v1/procedure-orders", order);
    }

    record AdmitRequest(
            @NotNull UUID patientId,
            @NotNull UUID wardId,
            UUID bedId,
            @NotNull UUID attendingDoctorId,
            @Size(max = 1000) String reason,
            @NotNull LocalDate expectedDischargeDate) {}

    record TransferRequest(
            @NotNull Long expectedVersion,
            @NotNull UUID wardId,
            UUID bedId,
            @Size(max = 1000) String reason) {}

    record ExpectedDischargeRequest(
            @NotNull Long expectedVersion, @NotNull LocalDate date) {}

    record AttendingDoctorRequest(
            @NotNull Long expectedVersion, @NotNull UUID doctorId) {}

    record DischargeRequest(
            @NotNull Long expectedVersion,
            @NotNull DischargeDisposition disposition,
            @Size(max = 4000) String note,
            Boolean cancelPendingProcedures) {}

    record OrderProcedureRequest(
            @NotNull @Size(max = 24) String code,
            @NotNull Priority priority,
            Instant dueAt,
            @Size(max = 2000) String instructions) {}

    record AdmissionListItem(
            UUID id,
            long version,
            UUID patientId,
            String hospitalNumber,
            String patientName,
            UUID wardId,
            String ward,
            UUID bedId,
            String bed,
            UUID attendingDoctorId,
            String attendingDoctor,
            Instant admittedAt,
            LocalDate expectedDischargeDate) {

        static AdmissionListItem of(AdmissionSummary s) {
            Admission a = s.admission();
            return new AdmissionListItem(
                    a.id().value(),
                    a.version(),
                    a.patientId().value(),
                    s.patient().hospitalNumber(),
                    s.patient().givenName() + " " + s.patient().familyName(),
                    a.currentWard().value(),
                    s.labels().ward(a.currentWard()),
                    a.currentBed().value(),
                    s.labels().bed(a.currentBed()),
                    a.attendingDoctorId().value(),
                    s.labels().staff(a.attendingDoctorId()),
                    a.admittedAt(),
                    a.expectedDischargeDate());
        }
    }

    record AdmissionDetailsResponse(
            AdmissionView admission,
            UUID patientId,
            String hospitalNumber,
            String patientName,
            LocalDate dateOfBirth,
            List<ProcedureView> procedures) {}
}
