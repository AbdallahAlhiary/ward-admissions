package io.github.abdallahalhiary.wardadmissions.staff.domain;

/**
 * Staff roles. Administrators run the hospital's structure (staff, wards, beds, procedure catalogue, occupancy) and
 * never see clinical records. Doctors and nurses see clinical records only for patients in their care; see
 * {@code access.domain.ClinicalAccessPolicy}.
 */
public enum Role {
    ADMIN,
    DOCTOR,
    NURSE;

    public boolean isClinical() {
        return this != ADMIN;
    }
}
