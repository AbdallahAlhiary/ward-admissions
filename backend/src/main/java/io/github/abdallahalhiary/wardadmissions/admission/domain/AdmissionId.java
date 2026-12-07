package io.github.abdallahalhiary.wardadmissions.admission.domain;

import java.util.Objects;
import java.util.UUID;

public record AdmissionId(UUID value) {
    public AdmissionId {
        Objects.requireNonNull(value, "value");
    }

    public static AdmissionId random() {
        return new AdmissionId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
