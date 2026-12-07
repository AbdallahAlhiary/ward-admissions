package io.github.abdallahalhiary.wardadmissions.admission.domain;

/** ACTIVE -> DISCHARGED, never back. A discharged admission is history and cannot be changed. */
public enum AdmissionStatus {
    ACTIVE,
    DISCHARGED
}
