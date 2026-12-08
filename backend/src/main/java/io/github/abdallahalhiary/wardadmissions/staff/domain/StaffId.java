package io.github.abdallahalhiary.wardadmissions.staff.domain;

import java.util.Objects;
import java.util.UUID;

public record StaffId(UUID value) {

    /** The actor of audit events that no signed-in staff member caused, such as a failed sign-in. */
    public static final StaffId ANONYMOUS = new StaffId(new UUID(0, 0));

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
