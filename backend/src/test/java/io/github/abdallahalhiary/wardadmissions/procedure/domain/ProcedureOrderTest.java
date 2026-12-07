package io.github.abdallahalhiary.wardadmissions.procedure.domain;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.invalid;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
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

class ProcedureOrderTest {

    static final Instant NOW = Instant.parse("2026-03-02T08:00:00Z");
    final StaffId doctor = StaffId.random();
    final StaffId nurse = StaffId.random();
    final Bed bed = Bed.create(Room.create(WardId.random(), "R1"), "M-1");
    final Admission admission = Admission.admit(
            PatientId.random(), bed, doctor, "x", LocalDate.of(2026, 3, 5), doctor, NOW, ZoneId.of("Asia/Amman"));
    final ProcedureType cbc = ProcedureType.define("blood-cbc", "Full blood count");

    ProcedureOrder pending() {
        return ProcedureOrder.place(admission, cbc, Priority.URGENT, null, "Fasting", doctor, NOW);
    }

    @Test
    void placedOrdersArePendingAndDueNowByDefault() {
        ProcedureOrder o = pending();
        assertThat(o.isPending()).isTrue();
        assertThat(o.dueAt()).isEqualTo(NOW);
        assertThat(o.code().value()).isEqualTo("BLOOD-CBC");
        assertThat(o.patientId()).isEqualTo(admission.patientId());
    }

    @Test
    void dueTimeWindow() {
        invalid(
                "dueAt",
                () -> ProcedureOrder.place(
                        admission, cbc, Priority.ROUTINE, NOW.minus(Duration.ofMinutes(16)), null, doctor, NOW));
        invalid(
                "dueAt",
                () -> ProcedureOrder.place(
                        admission, cbc, Priority.ROUTINE, NOW.plus(Duration.ofDays(31)), null, doctor, NOW));
        // A form that sat open for ten minutes is accepted and the due time is moved up to now.
        assertThat(ProcedureOrder.place(
                                admission, cbc, Priority.ROUTINE, NOW.minus(Duration.ofMinutes(10)), null, doctor, NOW)
                        .dueAt())
                .isEqualTo(NOW);
    }

    @Test
    void cannotOrderForADischargedPatientOrFromARetiredType() {
        Admission gone = admission.discharge(DischargeDisposition.HOME, null, doctor, NOW.plusSeconds(60));
        rule(
                BusinessRule.ADMISSION_NOT_ACTIVE,
                () -> ProcedureOrder.place(gone, cbc, Priority.ROUTINE, null, null, doctor, NOW));
        rule(
                BusinessRule.PROCEDURE_TYPE_INACTIVE,
                () -> ProcedureOrder.place(admission, cbc.retire(), Priority.ROUTINE, null, null, doctor, NOW));
    }

    @Test
    void anOrderIsClosedExactlyOnce() {
        ProcedureOrder done = pending().complete(nurse, "Sample sent", NOW.plusSeconds(600));
        assertThat(done.status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(done.closedBy()).isEqualTo(nurse);
        rule(BusinessRule.PROCEDURE_NOT_PENDING, () -> done.complete(nurse, null, NOW));
        rule(BusinessRule.PROCEDURE_NOT_PENDING, () -> done.cancel(doctor, "x", NOW));

        ProcedureOrder cancelled = pending().cancel(doctor, "Duplicate order", NOW);
        rule(BusinessRule.PROCEDURE_NOT_PENDING, () -> cancelled.complete(nurse, null, NOW));
    }

    @Test
    void cancellingNeedsAReason() {
        invalid("reason", () -> pending().cancel(doctor, " ", NOW));
    }

    @Test
    void overdueOnlyWhilePending() {
        ProcedureOrder o = pending();
        Instant later = NOW.plus(Duration.ofHours(1));
        assertThat(o.isOverdue(later)).isTrue();
        assertThat(o.complete(nurse, null, later).isOverdue(later)).isFalse();
    }

    @Test
    void priorityOrderIsStatUrgentRoutine() {
        assertThat(Priority.values()).containsExactly(Priority.STAT, Priority.URGENT, Priority.ROUTINE);
    }
}
