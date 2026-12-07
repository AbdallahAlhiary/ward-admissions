package io.github.abdallahalhiary.wardadmissions.patient.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import java.time.Instant;
import java.util.Objects;

/** A registered patient. Demographics only; admissions and procedures refer to the patient by id. */
public record Patient(
        PatientId id, HospitalNumber hospitalNumber, PatientDetails details, Instant registeredAt, long version)
        implements Versioned {

    public Patient {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(hospitalNumber, "hospitalNumber");
        Objects.requireNonNull(details, "details");
        Objects.requireNonNull(registeredAt, "registeredAt");
    }

    public static Patient register(HospitalNumber number, PatientDetails details, Instant now) {
        return new Patient(PatientId.random(), number, details, now, 0);
    }

    public Patient withDetails(PatientDetails newDetails) {
        return new Patient(id, hospitalNumber, newDetails, registeredAt, version);
    }

    public Patient withVersion(long newVersion) {
        return new Patient(id, hospitalNumber, details, registeredAt, newVersion);
    }

    public String displayName() {
        return details.givenName() + " " + details.familyName();
    }
}
