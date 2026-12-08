package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;

/** A successful sign-in: who it is, from the database, never from the request. */
public record SignedIn(StaffId staffId, String username, String displayName, Role role, boolean mustChangePassword) {}
