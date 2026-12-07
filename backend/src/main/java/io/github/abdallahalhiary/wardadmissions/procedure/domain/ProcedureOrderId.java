package io.github.abdallahalhiary.wardadmissions.procedure.domain;

import java.util.Objects;
import java.util.UUID;

public record ProcedureOrderId(UUID value) {
    public ProcedureOrderId {
        Objects.requireNonNull(value, "value");
    }

    public static ProcedureOrderId random() {
        return new ProcedureOrderId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
