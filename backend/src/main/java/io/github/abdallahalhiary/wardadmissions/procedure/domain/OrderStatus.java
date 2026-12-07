package io.github.abdallahalhiary.wardadmissions.procedure.domain;

/** PENDING -> COMPLETED or PENDING -> CANCELLED. Both end states are final. */
public enum OrderStatus {
    PENDING,
    COMPLETED,
    CANCELLED
}
