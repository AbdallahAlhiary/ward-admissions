package io.github.abdallahalhiary.wardadmissions.staff.domain;

import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A member of staff. Immutable: every change returns a new value with the same version, and the repository increments
 * the version when it stores it. Ward assignments define which patients a nurse cares for, and widen a doctor's access
 * beyond the patients they attend.
 *
 * <p>Smart Care had {@code Doctor} and {@code Nurse} subclasses of {@code Staff} that differed only in which menu they
 * saw. Here the role is data, and what a role may do is decided in one place.
 */
public record StaffMember(
        StaffId id, String username, String displayName, Role role, boolean active, Set<WardId> wards, long version)
        implements Versioned {

    private static final Pattern USERNAME = Pattern.compile("[a-z][a-z0-9._-]{2,31}");

    public StaffMember {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(role, "role");
        wards = Set.copyOf(wards);
        if (role == Role.ADMIN && !wards.isEmpty()) {
            throw new IllegalArgumentException("administrators have no ward assignments");
        }
    }

    public static StaffMember create(String username, String displayName, Role role) {
        Checks checks = Checks.start();
        String cleanUsername = checks.matches(
                "username",
                username == null ? null : username.toLowerCase(java.util.Locale.ROOT),
                USERNAME,
                "3-32 characters: lower-case letters, digits, '.', '_' or '-', starting with a letter");
        String cleanName = checks.text("displayName", displayName, 100);
        checks.notNull(role, "role");
        checks.throwIfInvalid();
        return new StaffMember(StaffId.random(), cleanUsername, cleanName, role, true, Set.of(), 0);
    }

    public StaffMember deactivate() {
        return new StaffMember(id, username, displayName, role, false, wards, version);
    }

    public StaffMember assignTo(WardId ward) {
        if (role == Role.ADMIN) {
            throw new BusinessRuleException(
                    BusinessRule.WARD_ASSIGNMENT_ROLE, "administrators are not assigned to wards");
        }
        requireActive();
        Set<WardId> updated = new HashSet<>(wards);
        updated.add(ward);
        return new StaffMember(id, username, displayName, role, active, updated, version);
    }

    public StaffMember unassignFrom(WardId ward) {
        Set<WardId> updated = new HashSet<>(wards);
        updated.remove(ward);
        return new StaffMember(id, username, displayName, role, active, updated, version);
    }

    public void requireActive() {
        if (!active) {
            throw new BusinessRuleException(BusinessRule.STAFF_INACTIVE, "staff member " + username + " is inactive");
        }
    }

    public boolean isActiveDoctor() {
        return active && role == Role.DOCTOR;
    }

    public boolean worksOn(WardId ward) {
        return active && wards.contains(ward);
    }

    public StaffMember withVersion(long newVersion) {
        return new StaffMember(id, username, displayName, role, active, wards, newVersion);
    }
}
