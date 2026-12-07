package io.github.abdallahalhiary.wardadmissions.admission.application;

import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.time.LocalDate;

/** @param bedId a specific bed, or {@code null} to take any free bed on the ward */
public record AdmitPatient(
        PatientId patientId,
        WardId wardId,
        BedId bedId,
        StaffId attendingDoctorId,
        String reason,
        LocalDate expectedDischargeDate) {}
