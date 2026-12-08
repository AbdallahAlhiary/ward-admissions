package io.github.abdallahalhiary.wardadmissions.audit.domain;

public enum AuditAction {
    PATIENT_REGISTERED,
    PATIENT_DETAILS_CHANGED,
    PATIENT_RECORD_VIEWED,
    PATIENT_ADMITTED,
    PATIENT_TRANSFERRED,
    EXPECTED_DISCHARGE_CHANGED,
    ATTENDING_DOCTOR_CHANGED,
    PATIENT_DISCHARGED,
    PROCEDURE_ORDERED,
    PROCEDURE_COMPLETED,
    PROCEDURE_CANCELLED,
    WARD_CREATED,
    ROOM_CREATED,
    BED_CREATED,
    BED_TAKEN_OUT_OF_SERVICE,
    BED_RETURNED_TO_SERVICE,
    STAFF_CREATED,
    STAFF_DEACTIVATED,
    STAFF_ASSIGNED_TO_WARD,
    STAFF_UNASSIGNED_FROM_WARD,
    PROCEDURE_TYPE_DEFINED,
    PROCEDURE_TYPE_RETIRED,
    ACCESS_DENIED,
    LOGIN_SUCCEEDED,
    LOGIN_FAILED,
    LOGIN_THROTTLED,
    LOGOUT,
    SESSION_EXPIRED,
    PASSWORD_CHANGED,
    PASSWORD_RESET,
    DEMO_RESET;

    /** Events about patients' care. Administrators see that they happened, never which record they concern. */
    public boolean isClinical() {
        return switch (this) {
            case PATIENT_REGISTERED,
                    PATIENT_DETAILS_CHANGED,
                    PATIENT_RECORD_VIEWED,
                    PATIENT_ADMITTED,
                    PATIENT_TRANSFERRED,
                    EXPECTED_DISCHARGE_CHANGED,
                    ATTENDING_DOCTOR_CHANGED,
                    PATIENT_DISCHARGED,
                    PROCEDURE_ORDERED,
                    PROCEDURE_COMPLETED,
                    PROCEDURE_CANCELLED -> true;
            default -> false;
        };
    }
}
