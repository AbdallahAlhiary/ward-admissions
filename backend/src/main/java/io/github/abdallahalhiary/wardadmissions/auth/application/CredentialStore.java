package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.util.Optional;

/** The only port that reads or writes password hashes. */
public interface CredentialStore {

    Optional<Credential> findByUsername(String username);

    Optional<Credential> findByStaff(StaffId staffId);

    /** Sets the password hash, creating the credential if the account has none. Leaves system_managed unchanged. */
    void setPassword(StaffId staffId, String passwordHash, Instant changedAt, boolean mustChange);

    /**
     * Marks an account as owned by the deployment (the demo accounts): its password cannot be changed or reset through
     * the application and it cannot be deactivated, so one visitor cannot lock the others out.
     */
    void markSystemManaged(StaffId staffId);
}
