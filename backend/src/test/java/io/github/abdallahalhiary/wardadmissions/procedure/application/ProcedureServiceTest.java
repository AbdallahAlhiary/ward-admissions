package io.github.abdallahalhiary.wardadmissions.procedure.application;

import static io.github.abdallahalhiary.wardadmissions.support.Expect.conflict;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.denied;
import static io.github.abdallahalhiary.wardadmissions.support.Expect.rule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.TransferPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.OrderStatus;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureCode;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ConflictException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ProcedureServiceTest {

    final Hospital h = new Hospital();
    final PatientId lina = h.registerPatient("Lina", "Haddad");
    final AdmissionId linaAdmission = h.admitToMed(lina, 0);

    ProcedureOrderId order(AdmissionId admission, String code, Priority priority, Duration dueIn) {
        return h.procedures.order(
                h.drHaddad,
                IdempotencyKey.random(),
                new OrderProcedure(admission, code, priority, h.clock.instant().plus(dueIn), null));
    }

    @Test
    void doctorOrdersNurseCompletes() {
        ProcedureOrderId id = order(linaAdmission, "blood-cbc", Priority.URGENT, Duration.ZERO);
        h.procedures.complete(h.nurseMed, IdempotencyKey.random(), id, 0, "Sample sent to lab");
        assertThat(h.order(id).status()).isEqualTo(OrderStatus.COMPLETED);
        assertThat(h.order(id).closedBy()).isEqualTo(h.nurseMed);
        assertThat(h.audit(AuditAction.PROCEDURE_ORDERED)).hasSize(1);
        assertThat(h.audit(AuditAction.PROCEDURE_COMPLETED)).hasSize(1);
    }

    @Test
    void whoMayOrderCompleteAndCancel() {
        denied(() -> h.procedures.order(
                h.nurseMed,
                IdempotencyKey.random(),
                new OrderProcedure(linaAdmission, "BLOOD-CBC", Priority.ROUTINE, null, null)));
        denied(() -> h.procedures.order(
                h.drNasser,
                IdempotencyKey.random(),
                new OrderProcedure(linaAdmission, "BLOOD-CBC", Priority.ROUTINE, null, null)));
        ProcedureOrderId id = order(linaAdmission, "BLOOD-CBC", Priority.ROUTINE, Duration.ZERO);
        denied(() -> h.procedures.complete(h.nurseSurg, IdempotencyKey.random(), id, 0, null));
        denied(() -> h.procedures.cancel(h.nurseMed, IdempotencyKey.random(), id, 0, "Not needed"));
        h.procedures.cancel(h.drHaddad, IdempotencyKey.random(), id, 0, "Not needed");
        assertThat(h.order(id).status()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void unknownAndRetiredProcedures() {
        assertThatThrownBy(() -> order(linaAdmission, "MRI-BRAIN", Priority.ROUTINE, Duration.ZERO))
                .isInstanceOf(NotFoundException.class);
        h.catalog.retire(h.admin, ProcedureCode.parse("XRAY-CHEST"));
        rule(
                BusinessRule.PROCEDURE_TYPE_INACTIVE,
                () -> order(linaAdmission, "XRAY-CHEST", Priority.ROUTINE, Duration.ZERO));
    }

    @Test
    void completingTwiceIsRefusedUnlessItIsTheSameRequestRepeated() {
        ProcedureOrderId id = order(linaAdmission, "BLOOD-CBC", Priority.ROUTINE, Duration.ZERO);
        IdempotencyKey key = IdempotencyKey.random();
        h.procedures.complete(h.nurseMed, key, id, 0, "Done");
        h.procedures.complete(h.nurseMed, key, id, 0, "Done"); // double click: same request, no error
        assertThat(h.audit(AuditAction.PROCEDURE_COMPLETED)).hasSize(1);
        // A separate attempt based on the old version is told the order changed.
        conflict(
                ConflictException.Reason.STALE_VERSION,
                () -> h.procedures.complete(h.drHaddad, IdempotencyKey.random(), id, 0, "Done"));
        // An attempt based on the current version is told why it cannot complete again.
        rule(
                BusinessRule.PROCEDURE_NOT_PENDING,
                () -> h.procedures.complete(h.drHaddad, IdempotencyKey.random(), id, 1, "Done"));
    }

    @Test
    void nothingCanBeRecordedAfterDischarge() {
        ProcedureOrderId id = order(linaAdmission, "BLOOD-CBC", Priority.ROUTINE, Duration.ZERO);
        h.admissions.discharge(
                h.drHaddad,
                IdempotencyKey.random(),
                new DischargePatient(linaAdmission, 0, DischargeDisposition.HOME, null, true));
        rule(
                BusinessRule.ADMISSION_NOT_ACTIVE,
                () -> h.procedures.order(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new OrderProcedure(linaAdmission, "BLOOD-CBC", Priority.ROUTINE, null, null)));
        // The ward nurse lost access at discharge; the attending doctor is told the stay has ended.
        denied(() -> h.procedures.complete(h.nurseMed, IdempotencyKey.random(), id, 1, null));
        rule(
                BusinessRule.ADMISSION_NOT_ACTIVE,
                () -> h.procedures.complete(h.drHaddad, IdempotencyKey.random(), id, 1, null));
    }

    @Test
    void worklistShowsPendingWorkOnTheNursesWardsMostUrgentFirst() {
        PatientId sami = h.registerPatient("Sami", "Khoury");
        AdmissionId samiAdmission = h.admitToMed(sami, 1);
        PatientId huda = h.registerPatient("Huda", "Faris");
        AdmissionId hudaAdmission = h.admitToMed(huda, 2);
        h.admissions.transfer(
                h.drHaddad, IdempotencyKey.random(), new TransferPatient(hudaAdmission, 0, h.surg, null, "Surgery"));

        ProcedureOrderId routine = order(linaAdmission, "OBS-4H", Priority.ROUTINE, Duration.ofHours(1));
        ProcedureOrderId urgentLater = order(samiAdmission, "XRAY-CHEST", Priority.URGENT, Duration.ofHours(2));
        ProcedureOrderId urgentSoon = order(linaAdmission, "BLOOD-CBC", Priority.URGENT, Duration.ofMinutes(30));
        ProcedureOrderId stat = order(samiAdmission, "BLOOD-CBC", Priority.STAT, Duration.ofHours(3));
        ProcedureOrderId done = order(samiAdmission, "OBS-4H", Priority.STAT, Duration.ZERO);
        h.procedures.complete(h.nurseMed, IdempotencyKey.random(), done, 0, null);
        order(hudaAdmission, "OBS-4H", Priority.STAT, Duration.ZERO); // on SURG now: not on the MED list

        h.clock.advance(Duration.ofMinutes(45));
        var list = h.procedures.worklist(h.nurseMed);
        assertThat(list).extracting(WorklistItem::orderId).containsExactly(stat, urgentSoon, urgentLater, routine);
        assertThat(list.get(1).overdue()).isTrue();
        assertThat(list.get(0).overdue()).isFalse();
        assertThat(list.get(0).patientName()).isEqualTo("Sami Khoury");
        assertThat(list.get(0).procedureName()).isEqualTo("Full blood count");
        assertThat(list.get(0).bedLabel()).isEqualTo("M-2");

        assertThat(h.procedures.worklist(h.nurseSurg))
                .singleElement()
                .satisfies(i -> assertThat(i.patientName()).isEqualTo("Huda Faris"));
        denied(() -> h.procedures.worklist(h.admin));
    }
}
