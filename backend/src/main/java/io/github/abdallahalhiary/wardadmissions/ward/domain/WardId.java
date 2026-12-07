package io.github.abdallahalhiary.wardadmissions.ward.domain;

import java.util.Objects;
import java.util.UUID;

public record WardId(UUID value) {
    public WardId {
        Objects.requireNonNull(value, "value");
    }

    public static WardId random() {
        return new WardId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
