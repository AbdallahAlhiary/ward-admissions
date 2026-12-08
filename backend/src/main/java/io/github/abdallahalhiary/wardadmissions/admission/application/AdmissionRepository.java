package io.github.abdallahalhiary.wardadmissions.admission.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.List;
import java.util.Optional;

/**
 * Admissions with their bed stays. The schema backs the service's checks: at most one active admission per patient
 * (partial unique index) and no two overlapping stays on one bed (exclusion constraint).
 */
public interface AdmissionRepository {

    Optional<Admission> findById(AdmissionId id);

    Optional<Admission> findActiveByPatient(PatientId patient);

    Optional<Admission> findActiveByBed(BedId bed);

    /** All admissions of a patient, newest first. */
    List<Admission> findByPatient(PatientId patient);

    List<Admission> findActiveInWard(WardId ward);

    long countActiveAttendedBy(StaffId doctor);

    List<Admission> findActiveAttendedBy(StaffId doctor);

    void insert(Admission admission);

    /** Stores the change if the stored version still equals {@code admission.version()}; returns it with version + 1. */
    Admission update(Admission admission);

    /** Locks the admission row; every change to an admission or its procedure orders takes this lock first. */
    Admission lock(AdmissionId id);
}
