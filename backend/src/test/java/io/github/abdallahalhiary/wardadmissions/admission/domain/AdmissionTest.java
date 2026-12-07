package io.github.abdallahalhiary.wardadmissions.admission.domain;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Bed;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Room;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class AdmissionTest {

    static final ZoneId AMMAN = ZoneId.of("Asia/Amman");
    // 23:30 on 1 March in Amman, 21:30 UTC: the local date is what counts for "today".
    static final Instant NOW = Instant.parse("2026-03-01T20:30:00Z");
    static final LocalDate TODAY = LocalDate.of(2026, 3, 1);

    final WardId ward = WardId.random();
    final Room room = Room.create(ward, "Room 1");
    final Bed bed1 = Bed.create(room, "M-1");
    final Bed bed2 = Bed.create(room, "M-2");
    final StaffId doctor = StaffId.random();

    Admission admit(LocalDate expected) {
        return Admission.admit(PatientId.random(), bed1, doctor, "Chest pain", expected, doctor, NOW, AMMAN);
    }

    @Test
    void admissionStartsActiveWithOneOpenStay() {
        Admission a = admit(TODAY.plusDays(3));
        assertThat(a.isActive()).isTrue();
        assertThat(a.currentBed()).isEqualTo(bed1.id());
        assertThat(a.stays())
                .singleElement()
                .satisfies(s -> assertThat(s.isOpen()).isTrue());
        assertThat(a.version()).isZero();
    }

    @Test
    void expectedDischargeUsesTheHospitalsLocalDate() {
        // Amman is UTC+3: one hour later it is 2 March there and still 1 March in UTC.
        Instant later = NOW.plus(Duration.ofHours(1));
        assertThat(Admission.admit(PatientId.random(), bed1, doctor, "x", TODAY, doctor, NOW, AMMAN)
                        .expectedDischargeDate())
                .isEqualTo(TODAY);
        invalid(
                "expectedDischargeDate",
                () -> Admission.admit(PatientId.random(), bed1, doctor, "x", TODAY, doctor, later, AMMAN));
    }

    @Test
    void expectedDischargeMustBeTodayOrLaterAndWithinAYear() {
        invalid("expectedDischargeDate", () -> admit(TODAY.minusDays(1)));
        invalid("expectedDischargeDate", () -> admit(TODAY.plusDays(366)));
        invalid("expectedDischargeDate", () -> admit(null));
        assertThat(admit(TODAY.plusDays(365)).expectedDischargeDate()).isEqualTo(TODAY.plusDays(365));
    }

    @Test
    void reasonIsRequired() {
        invalid("reason", () -> Admission.admit(PatientId.random(), bed1, doctor, "  ", TODAY, doctor, NOW, AMMAN));
    }

    @Test
    void cannotAdmitToABedOutOfService() {
        Bed broken = bed1.takeOutOfService("Bed rail broken");
        rule(
                BusinessRule.BED_OUT_OF_SERVICE,
                () -> Admission.admit(PatientId.random(), broken, doctor, "x", TODAY, doctor, NOW, AMMAN));
    }

    @Test
    void transferClosesTheCurrentStayAndOpensTheNextAtTheSameInstant() {
        Instant at = NOW.plus(Duration.ofHours(5));
        Admission moved = admit(TODAY.plusDays(2)).transferTo(bed2, "Closer to nursing station", at);
        assertThat(moved.stays()).hasSize(2);
        assertThat(moved.stays().get(0).endedAt()).isEqualTo(at);
        assertThat(moved.stays().get(1).startedAt()).isEqualTo(at);
        assertThat(moved.currentBed()).isEqualTo(bed2.id());
    }

    @Test
    void transferRules() {
        Admission a = admit(TODAY.plusDays(2));
        rule(BusinessRule.TRANSFER_TO_SAME_BED, () -> a.transferTo(bed1, "x", NOW));
        rule(BusinessRule.BED_OUT_OF_SERVICE, () -> a.transferTo(bed2.takeOutOfService("Cleaning"), "x", NOW));
        invalid("reason", () -> a.transferTo(bed2, null, NOW));
    }

    @Test
    void aClockThatWentBackwardsIsRefusedRatherThanWritingAnInvertedStay() {
        Admission a = admit(TODAY.plusDays(2));
        assertThatThrownBy(() -> a.discharge(DischargeDisposition.HOME, null, doctor, NOW.minusSeconds(1)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void dischargeEndsTheStayAndIsFinal() {
        Instant at = NOW.plus(Duration.ofDays(2));
        Admission done = admit(TODAY.plusDays(2)).discharge(DischargeDisposition.HOME, "Well", doctor, at);
        assertThat(done.isActive()).isFalse();
        assertThat(done.currentBed()).isNull();
        assertThat(done.stays().getLast().endedAt()).isEqualTo(at);
        assertThat(done.discharge().disposition()).isEqualTo(DischargeDisposition.HOME);

        rule(BusinessRule.ADMISSION_NOT_ACTIVE, () -> done.discharge(DischargeDisposition.HOME, null, doctor, at));
        rule(BusinessRule.ADMISSION_NOT_ACTIVE, () -> done.transferTo(bed2, "x", at));
        rule(BusinessRule.ADMISSION_NOT_ACTIVE, () -> done.changeExpectedDischarge(TODAY.plusDays(9), at, AMMAN));
        rule(BusinessRule.ADMISSION_NOT_ACTIVE, () -> done.changeAttendingDoctor(StaffId.random()));
    }

    @Test
    void changingTheExpectedDischarge() {
        Admission a = admit(TODAY.plusDays(2));
        Instant later = NOW.plus(Duration.ofDays(3));
        assertThat(a.changeExpectedDischarge(TODAY.plusDays(10), later, AMMAN).expectedDischargeDate())
                .isEqualTo(TODAY.plusDays(10));
        rule(BusinessRule.EXPECTED_DISCHARGE_UNCHANGED, () -> a.changeExpectedDischarge(TODAY.plusDays(2), NOW, AMMAN));
        // Three days in, the old date has passed: a new date must not be in the past either.
        invalid("expectedDischargeDate", () -> a.changeExpectedDischarge(TODAY.plusDays(1), later, AMMAN));
        // The one-year limit counts from admission, not from today.
        invalid("expectedDischargeDate", () -> a.changeExpectedDischarge(TODAY.plusDays(366), later, AMMAN));
    }

    @Test
    void attendingDoctorChangeMustChangeSomething() {
        Admission a = admit(TODAY.plusDays(2));
        rule(BusinessRule.ATTENDING_UNCHANGED, () -> a.changeAttendingDoctor(doctor));
        StaffId other = StaffId.random();
        assertThat(a.changeAttendingDoctor(other).attendingDoctorId()).isEqualTo(other);
    }

    @Test
    void inconsistentStatesCannotBeConstructed() {
        Admission a = admit(TODAY.plusDays(2));
        assertThatThrownBy(() -> new Admission(
                        a.id(),
                        a.patientId(),
                        a.attendingDoctorId(),
                        a.reason(),
                        a.admittedAt(),
                        a.admittedBy(),
                        a.expectedDischargeDate(),
                        AdmissionStatus.DISCHARGED,
                        a.stays(),
                        null,
                        0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
