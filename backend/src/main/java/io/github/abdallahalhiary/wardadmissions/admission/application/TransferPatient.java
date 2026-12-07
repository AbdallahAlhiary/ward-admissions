package io.github.abdallahalhiary.wardadmissions.admission.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;

/** @param bedId a specific bed, or {@code null} to take any free bed on the target ward */
public record TransferPatient(
        AdmissionId admissionId, long expectedVersion, WardId wardId, BedId bedId, String reason) {}
