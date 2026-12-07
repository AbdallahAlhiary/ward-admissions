package io.github.abdallahalhiary.wardadmissions.patient.application;

import io.github.abdallahalhiary.wardadmissions.patient.domain.HospitalNumber;
import io.github.abdallahalhiary.wardadmissions.patient.domain.NameKey;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PatientRepository {

    Optional<Patient> findById(PatientId id);

    Optional<Patient> findByHospitalNumber(HospitalNumber number);

    /** Possible duplicates: same normalised name and date of birth. */
    List<Patient> findByNameKeyAndBirthDate(NameKey nameKey, LocalDate dateOfBirth);

    /** Patients whose normalised name contains every word of the query, best matches first. */
    List<Patient> searchByName(NameKey query, int limit);

    HospitalNumber nextHospitalNumber();

    void insert(Patient patient);

    /** Stores the change if the stored version still equals {@code patient.version()}; returns it with version + 1. */
    Patient update(Patient patient);

    /**
     * Locks the patient row for the rest of the transaction. Taken before any admission change for this patient, so
     * two admissions of the same patient are decided one after the other.
     */
    Patient lock(PatientId id);

    /**
     * Serialises registrations of the same person (same name key and date of birth), so two clerks registering the
     * same walk-in at the same moment cannot both pass the duplicate check. PostgreSQL: transaction advisory lock.
     */
    void lockRegistration(NameKey nameKey, LocalDate dateOfBirth);
}
