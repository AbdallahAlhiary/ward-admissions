package io.github.abdallahalhiary.wardadmissions.admission.domain;

import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * One hospital stay, from admission to discharge, possibly across several beds.
 *
 * <p>This aggregate checks everything that depends only on the admission itself: lifecycle, dates, transfer to the same
 * bed. Rules that need other records (is the bed free, does the patient already have an active admission, are there
 * pending procedures) live in {@code AdmissionService}, which checks them inside the same transaction that stores the
 * change.
 *
 * <p>All event times come from the server clock. Smart Care let users type admission and discharge dates and accepted
 * a discharge before the admission and a 40th of the 13th month.
 */
public record Admission(
        AdmissionId id,
        PatientId patientId,
        StaffId attendingDoctorId,
        String reason,
        Instant admittedAt,
        StaffId admittedBy,
        LocalDate expectedDischargeDate,
        AdmissionStatus status,
        List<BedStay> stays,
        Discharge discharge,
        long version)
        implements Versioned {

    /** Longest planned stay accepted when admitting or extending. A real case past this needs an explicit extension. */
    public static final int MAX_PLANNED_STAY_DAYS = 365;

    public Admission {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(patientId, "patientId");
        Objects.requireNonNull(attendingDoctorId, "attendingDoctorId");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(admittedAt, "admittedAt");
        Objects.requireNonNull(admittedBy, "admittedBy");
        Objects.requireNonNull(expectedDischargeDate, "expectedDischargeDate");
        Objects.requireNonNull(status, "status");
        stays = List.copyOf(stays);
        if (stays.isEmpty()) {
            throw new IllegalArgumentException("an admission has at least one bed stay");
        }
        if ((status == AdmissionStatus.DISCHARGED) != (discharge != null)) {
            throw new IllegalArgumentException("discharge details are present exactly when discharged");
        }
        long open = stays.stream().filter(BedStay::isOpen).count();
        if (open != (status == AdmissionStatus.ACTIVE ? 1 : 0)
                || (open == 1 && !stays.getLast().isOpen())) {
            throw new IllegalArgumentException("an active admission has exactly one open stay, the last one");
        }
    }

    public static Admission admit(
            PatientId patientId,
            Bed bed,
            StaffId attendingDoctorId,
            String reason,
            LocalDate expectedDischargeDate,
            StaffId admittedBy,
            Instant now,
            ZoneId zone) {
        Checks checks = Checks.start();
        checks.notNull(patientId, "patientId");
        checks.notNull(bed, "bedId");
        checks.notNull(attendingDoctorId, "attendingDoctorId");
        String cleanReason = checks.text("reason", reason, 500);
        LocalDate today = LocalDate.ofInstant(now, zone);
        checkExpectedDischarge(checks, expectedDischargeDate, today, today);
        checks.throwIfInvalid();
        bed.requireInService();
        return new Admission(
                AdmissionId.random(),
                patientId,
                attendingDoctorId,
                cleanReason,
                now,
                admittedBy,
                expectedDischargeDate,
                AdmissionStatus.ACTIVE,
                List.of(new BedStay(bed.id(), bed.wardId(), now, null, null)),
                null,
                0);
    }

    public Admission transferTo(Bed target, String transferReason, Instant now) {
        requireActive();
        Checks checks = Checks.start();
        checks.notNull(target, "bedId");
        String cleanReason = checks.text("reason", transferReason, 300);
        checks.throwIfInvalid();
        if (target.id().equals(currentBed())) {
            throw new BusinessRuleException(BusinessRule.TRANSFER_TO_SAME_BED, "the patient is already in this bed");
        }
        target.requireInService();
        requireNotBefore(now, currentStay().startedAt());
        List<BedStay> updated = new ArrayList<>(stays);
        updated.set(updated.size() - 1, currentStay().endAt(now));
        updated.add(new BedStay(target.id(), target.wardId(), now, null, cleanReason));
        return new Admission(
                id,
                patientId,
                attendingDoctorId,
                reason,
                admittedAt,
                admittedBy,
                expectedDischargeDate,
                status,
                updated,
                null,
                version);
    }

    public Admission changeExpectedDischarge(LocalDate newDate, Instant now, ZoneId zone) {
        requireActive();
        Checks checks = Checks.start();
        checkExpectedDischarge(checks, newDate, LocalDate.ofInstant(admittedAt, zone), LocalDate.ofInstant(now, zone));
        checks.throwIfInvalid();
        if (newDate.equals(expectedDischargeDate)) {
            throw new BusinessRuleException(
                    BusinessRule.EXPECTED_DISCHARGE_UNCHANGED, "the expected discharge date is already " + newDate);
        }
        return new Admission(
                id,
                patientId,
                attendingDoctorId,
                reason,
                admittedAt,
                admittedBy,
                newDate,
                status,
                stays,
                null,
                version);
    }

    public Admission changeAttendingDoctor(StaffId doctor) {
        requireActive();
        if (doctor.equals(attendingDoctorId)) {
            throw new BusinessRuleException(BusinessRule.ATTENDING_UNCHANGED, "this doctor is already attending");
        }
        return new Admission(
                id,
                patientId,
                doctor,
                reason,
                admittedAt,
                admittedBy,
                expectedDischargeDate,
                status,
                stays,
                null,
                version);
    }

    public Admission discharge(DischargeDisposition disposition, String note, StaffId by, Instant now) {
        requireActive();
        Checks checks = Checks.start();
        checks.notNull(disposition, "disposition");
        String cleanNote = checks.optionalText("note", note, 2000);
        checks.throwIfInvalid();
        requireNotBefore(now, currentStay().startedAt());
        List<BedStay> updated = new ArrayList<>(stays);
        updated.set(updated.size() - 1, currentStay().endAt(now));
        return new Admission(
                id,
                patientId,
                attendingDoctorId,
                reason,
                admittedAt,
                admittedBy,
                expectedDischargeDate,
                AdmissionStatus.DISCHARGED,
                updated,
                new Discharge(now, disposition, cleanNote, by),
                version);
    }

    public boolean isActive() {
        return status == AdmissionStatus.ACTIVE;
    }

    public void requireActive() {
        if (!isActive()) {
            throw new BusinessRuleException(
                    BusinessRule.ADMISSION_NOT_ACTIVE, "admission " + id + " was discharged and can no longer change");
        }
    }

    public BedStay currentStay() {
        return isActive() ? stays.getLast() : null;
    }

    /** The bed the patient is in now, or {@code null} once discharged. */
    public BedId currentBed() {
        return isActive() ? stays.getLast().bedId() : null;
    }

    /** The ward the patient is on now, or {@code null} once discharged. */
    public WardId currentWard() {
        return isActive() ? stays.getLast().wardId() : null;
    }

    /** Every ward this admission has used, for record-level access checks on history. */
    public List<WardId> wardsVisited() {
        return stays.stream().map(BedStay::wardId).distinct().toList();
    }

    public Admission withVersion(long newVersion) {
        return new Admission(
                id,
                patientId,
                attendingDoctorId,
                reason,
                admittedAt,
                admittedBy,
                expectedDischargeDate,
                status,
                stays,
                discharge,
                newVersion);
    }

    private static void checkExpectedDischarge(Checks checks, LocalDate date, LocalDate admittedOn, LocalDate today) {
        checks.notNull(date, "expectedDischargeDate");
        if (date != null) {
            checks.require(!date.isBefore(today), "expectedDischargeDate", "must not be in the past");
            checks.require(
                    !date.isAfter(admittedOn.plusDays(MAX_PLANNED_STAY_DAYS)),
                    "expectedDischargeDate",
                    "must be within " + MAX_PLANNED_STAY_DAYS + " days of admission");
        }
    }

    private static void requireNotBefore(Instant now, Instant earlier) {
        if (now.isBefore(earlier)) {
            // The server clock went backwards (e.g. an NTP step). Refuse rather than write a stay that ends before it
            // starts; the database would reject it too.
            throw new IllegalStateException("clock is behind the last recorded event: " + now + " < " + earlier);
        }
    }
}
