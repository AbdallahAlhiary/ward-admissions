package io.github.abdallahalhiary.wardadmissions.staff.domain;

import java.util.Objects;
import java.util.UUID;

public record StaffId(UUID value) {
    public StaffId {
        Objects.requireNonNull(value, "value");
    }

    public static StaffId random() {
        return new StaffId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
