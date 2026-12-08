package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;

/**
 * What sign-in needs to know about an account. {@code passwordHash} is null for an account that has never been given a
 * password; it cannot sign in.
 */
public record Credential(
        StaffId staffId,
        String username,
        String displayName,
        Role role,
        boolean active,
        String passwordHash,
        boolean mustChange,
        boolean systemManaged) {

    @Override
    public String toString() {
        return "Credential[" + username + "]"; // never print the hash
    }
}
