package io.github.abdallahalhiary.wardadmissions.auth.application;

import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import java.util.List;

/** The signed-in staff member as stored now, with the wards they work on. */
public record CurrentUser(StaffMember staff, List<Ward> wards, boolean mustChangePassword, boolean demoAccount) {}
