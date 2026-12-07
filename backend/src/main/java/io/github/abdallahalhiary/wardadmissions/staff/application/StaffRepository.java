package io.github.abdallahalhiary.wardadmissions.staff.application;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import java.util.List;
import java.util.Optional;

public interface StaffRepository {

    Optional<StaffMember> findById(StaffId id);

    Optional<StaffMember> findByUsername(String username);

    List<StaffMember> all();

    void insert(StaffMember staff);

    /** Stores the change if the stored version still equals {@code staff.version()}; returns it with version + 1. */
    StaffMember update(StaffMember staff);

    /**
     * Locks the staff row. Taken when a doctor is made attending, and when a staff member is deactivated, so a doctor
     * cannot be deactivated while simultaneously being given a new patient.
     */
    StaffMember lock(StaffId id);
}
