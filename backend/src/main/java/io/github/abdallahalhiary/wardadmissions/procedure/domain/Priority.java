package io.github.abdallahalhiary.wardadmissions.procedure.domain;

/** Order priority, highest first. The worklist sorts by this before due time. */
public enum Priority {
    STAT,
    URGENT,
    ROUTINE
}
