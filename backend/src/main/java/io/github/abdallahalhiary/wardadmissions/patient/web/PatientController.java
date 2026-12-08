package io.github.abdallahalhiary.wardadmissions.patient.web;

import static io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests.IDEMPOTENCY_KEY;

import io.github.abdallahalhiary.wardadmissions.admission.web.ClinicalViews.AdmissionView;
import io.github.abdallahalhiary.wardadmissions.admission.web.ClinicalViews.ProcedureView;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRecord;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientService;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientSummary;
import io.github.abdallahalhiary.wardadmissions.patient.application.RegisterPatient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import io.github.abdallahalhiary.wardadmissions.platform.web.ApiRequests;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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

/** Patients: register, find, read the record (audited), correct details. */
@RestController
@RequestMapping("/api/v1/patients")
class PatientController {

    private final PatientService patients;

    PatientController(PatientService patients) {
        this.patients = patients;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ResponseEntity<PatientSummaryResponse> register(
            @AuthenticationPrincipal StaffPrincipal me,
            @RequestHeader(name = IDEMPOTENCY_KEY, required = false) String key,
            @Valid @RequestBody RegisterPatientRequest body) {
        PatientId id = patients.register(
                me.id(),
                ApiRequests.idempotencyKey(key),
                new RegisterPatient(
                        body.givenName(),
                        body.familyName(),
                        body.dateOfBirth(),
                        body.sex(),
                        body.phone(),
                        Boolean.TRUE.equals(body.confirmedNotDuplicate())));
        return ResponseEntity.created(java.net.URI.create("/api/v1/patients/" + id))
                .body(PatientSummaryResponse.of(patients.summary(me.id(), id)));
    }

    /** By hospital number (exact, {@code WA-...}) or by name (every word must match). At most 20 results. */
    @GetMapping
    List<PatientSummaryResponse> search(
            @AuthenticationPrincipal StaffPrincipal me, @RequestParam(name = "q", required = false) String query) {
        return patients.search(me.id(), query).stream()
                .map(PatientSummaryResponse::of)
                .toList();
    }

    /**
     * Name, hospital number, date of birth and sex: what search shows, for one patient. Any clinician may read it,
     * because a patient must be found and admitted before anyone is their care team; the clinical record stays
     * behind {@link #record}.
     */
    @GetMapping("/{id}/summary")
    PatientSummaryResponse summary(@AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id) {
        return PatientSummaryResponse.of(patients.summary(me.id(), new PatientId(id)));
    }

    @GetMapping("/{id}")
    PatientRecordResponse record(@AuthenticationPrincipal StaffPrincipal me, @PathVariable UUID id) {
        return PatientRecordResponse.of(patients.record(me.id(), new PatientId(id)));
    }

    @PutMapping("/{id}")
    ResponseEntity<Void> update(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable UUID id,
            @Valid @RequestBody UpdatePatientRequest body) {
        patients.changeDetails(
                me.id(),
                new PatientId(id),
                body.expectedVersion(),
                body.givenName(),
                body.familyName(),
                body.dateOfBirth(),
                body.sex(),
                body.phone());
        return ResponseEntity.noContent().build();
    }

    record RegisterPatientRequest(
            @Size(max = 200) String givenName,
            @Size(max = 200) String familyName,
            LocalDate dateOfBirth,
            Sex sex,
            @Size(max = 40) String phone,
            Boolean confirmedNotDuplicate) {}

    record UpdatePatientRequest(
            @NotNull Long expectedVersion,
            @Size(max = 200) String givenName,
            @Size(max = 200) String familyName,
            LocalDate dateOfBirth,
            Sex sex,
            @Size(max = 40) String phone) {}

    record PatientSummaryResponse(
            UUID id, String hospitalNumber, String givenName, String familyName, LocalDate dateOfBirth, Sex sex) {
        static PatientSummaryResponse of(PatientSummary p) {
            return new PatientSummaryResponse(
                    p.id().value(), p.hospitalNumber(), p.givenName(), p.familyName(), p.dateOfBirth(), p.sex());
        }
    }

    record PatientRecordResponse(
            UUID id,
            long version,
            String hospitalNumber,
            String givenName,
            String familyName,
            LocalDate dateOfBirth,
            Sex sex,
            @Nullable String phone,
            Instant registeredAt,
            List<AdmissionView> admissions,
            List<ProcedureView> procedures) {

        static PatientRecordResponse of(PatientRecord r) {
            Patient p = r.patient();
            return new PatientRecordResponse(
                    p.id().value(),
                    p.version(),
                    p.hospitalNumber().value(),
                    p.details().givenName(),
                    p.details().familyName(),
                    p.details().dateOfBirth(),
                    p.details().sex(),
                    p.details().phone(),
                    p.registeredAt(),
                    r.admissions().stream()
                            .map(a -> AdmissionView.of(a, r.labels()))
                            .toList(),
                    r.procedures().stream()
                            .map(o -> ProcedureView.of(o, r.labels()))
                            .toList());
        }
    }
}
