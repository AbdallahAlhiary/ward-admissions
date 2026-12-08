package io.github.abdallahalhiary.wardadmissions.admission.web;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.shared.application.Directory;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** How admissions and procedure orders appear in API responses (patient record, admission details). */
public final class ClinicalViews {

    private ClinicalViews() {}

    public record StayView(
            String ward,
            String bed,
            Instant from,
            @Nullable Instant until,
            @Nullable String transferReason) {}

    public record AdmissionView(
            UUID id,
            long version,
            UUID patientId,
            String status,
            Instant admittedAt,
            @Nullable String reason,
            UUID attendingDoctorId,
            String attendingDoctor,
            @Nullable UUID currentWardId,
            @Nullable String currentWard,
            @Nullable UUID currentBedId,
            @Nullable String currentBed,
            LocalDate expectedDischargeDate,
            @Nullable Instant dischargedAt,
            @Nullable String dischargeDisposition,
            @Nullable String dischargeNote,
            List<StayView> stays) {

        public static AdmissionView of(Admission a, Directory.Labels labels) {
            return new AdmissionView(
                    a.id().value(),
                    a.version(),
                    a.patientId().value(),
                    a.status().name(),
                    a.admittedAt(),
                    a.reason(),
                    a.attendingDoctorId().value(),
                    labels.staff(a.attendingDoctorId()),
                    a.isActive() ? a.currentWard().value() : null,
                    a.isActive() ? labels.ward(a.currentWard()) : null,
                    a.isActive() ? a.currentBed().value() : null,
                    a.isActive() ? labels.bed(a.currentBed()) : null,
                    a.expectedDischargeDate(),
                    a.discharge() == null ? null : a.discharge().at(),
                    a.discharge() == null ? null : a.discharge().disposition().name(),
                    a.discharge() == null ? null : a.discharge().note(),
                    a.stays().stream()
                            .map(s -> new StayView(
                                    labels.ward(s.wardId()),
                                    labels.bed(s.bedId()),
                                    s.startedAt(),
                                    s.endedAt(),
                                    s.transferReason()))
                            .toList());
        }
    }

    public record ProcedureView(
            UUID id,
            long version,
            UUID admissionId,
            String code,
            String name,
            String priority,
            String status,
            Instant dueAt,
            Instant orderedAt,
            String orderedBy,
            @Nullable String instructions,
            @Nullable Instant closedAt,
            @Nullable String closedBy,
            @Nullable String closingNote) {

        public static ProcedureView of(ProcedureOrder o, Directory.Labels labels) {
            return new ProcedureView(
                    o.id().value(),
                    o.version(),
                    o.admissionId().value(),
                    o.code().value(),
                    labels.procedure(o.code()),
                    o.priority().name(),
                    o.status().name(),
                    o.dueAt(),
                    o.orderedAt(),
                    labels.staff(o.orderedBy()),
                    o.instructions(),
                    o.closedAt(),
                    labels.staff(o.closedBy()),
                    o.closingNote());
        }
    }
}
