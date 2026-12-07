package io.github.abdallahalhiary.wardadmissions.procedure.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProcedureOrderRepository {

    Optional<ProcedureOrder> findById(ProcedureOrderId id);

    /** Orders of one admission, oldest first. */
    List<ProcedureOrder> findByAdmission(AdmissionId admission);

    List<ProcedureOrder> findPendingByAdmissions(Collection<AdmissionId> admissions);

    void insert(ProcedureOrder order);

    /** Stores the change if the stored version still equals {@code order.version()}; returns it with version + 1. */
    ProcedureOrder update(ProcedureOrder order);
}
