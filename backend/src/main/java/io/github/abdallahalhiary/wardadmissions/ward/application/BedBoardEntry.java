package io.github.abdallahalhiary.wardadmissions.ward.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedStatus;
import java.time.LocalDate;

/**
 * One bed on the bed board. The occupant fields are filled only when the viewer may see that patient's record;
 * otherwise an occupied bed shows as occupied with no name.
 */
public record BedBoardEntry(
        BedId bedId,
        long bedVersion,
        String room,
        String label,
        BedStatus status,
        String outOfServiceReason,
        boolean occupied,
        AdmissionId admissionId,
        String patientName,
        String hospitalNumber,
        LocalDate expectedDischargeDate) {}
