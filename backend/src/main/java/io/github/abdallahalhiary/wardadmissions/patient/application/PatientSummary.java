package io.github.abdallahalhiary.wardadmissions.patient.application;

import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import java.time.LocalDate;

/** Demographics only: what search returns to any doctor or nurse. */
public record PatientSummary(
        PatientId id, String hospitalNumber, String givenName, String familyName, LocalDate dateOfBirth, Sex sex) {

    public static PatientSummary of(Patient p) {
        return new PatientSummary(
                p.id(),
                p.hospitalNumber().value(),
                p.details().givenName(),
                p.details().familyName(),
                p.details().dateOfBirth(),
                p.details().sex());
    }
}
