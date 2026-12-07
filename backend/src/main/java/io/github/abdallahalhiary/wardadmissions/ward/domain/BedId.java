package io.github.abdallahalhiary.wardadmissions.ward.domain;

import java.util.Objects;
import java.util.UUID;

public record BedId(UUID value) {
    public BedId {
        Objects.requireNonNull(value, "value");
    }

    public static BedId random() {
        return new BedId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
