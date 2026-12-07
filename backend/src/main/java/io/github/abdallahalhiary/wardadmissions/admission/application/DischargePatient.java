package io.github.abdallahalhiary.wardadmissions.admission.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;

/**
 * @param cancelPendingProcedures discharge is refused while procedures are pending, unless the doctor explicitly asks
 *     for them to be cancelled as part of the discharge
 */
public record DischargePatient(
        AdmissionId admissionId,
        long expectedVersion,
        DischargeDisposition disposition,
        String note,
        boolean cancelPendingProcedures) {}
