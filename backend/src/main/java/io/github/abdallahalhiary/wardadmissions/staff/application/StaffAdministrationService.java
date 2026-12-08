package io.github.abdallahalhiary.wardadmissions.staff.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.auth.application.Credential;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialPorts;
import io.github.abdallahalhiary.wardadmissions.auth.application.ThrottleKeys;
import io.github.abdallahalhiary.wardadmissions.auth.domain.PasswordPolicy;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.domain.Ward;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.List;
import java.util.Map;

/**
 * Staff accounts, ward assignments and passwords chosen by an administrator. Administrators only, except the list of
 * active doctors, which clinicians need to pick an attending doctor.
 *
 * <p>A password set here is temporary: its owner must replace it at the next sign-in. Deactivating an account or
 * resetting its password ends the account's sessions in the same transaction.
 */
public final class StaffAdministrationService {

    private final UseCaseSupport support;
    private final StaffRepository staff;
    private final WardRepository wards;
    private final AdmissionRepository admissions;
    private final CredentialPorts ports;

    public StaffAdministrationService(
            UseCaseSupport support,
            StaffRepository staff,
            WardRepository wards,
            AdmissionRepository admissions,
            CredentialPorts ports) {
        this.support = support;
        this.staff = staff;
        this.wards = wards;
        this.admissions = admissions;
        this.ports = ports;
    }

    /** Creates an account that cannot sign in until an administrator sets a password. */
    public StaffId create(StaffId actorId, String username, String displayName, Role role) {
        return create(actorId, username, displayName, role, null);
    }

    /** Creates an account with a temporary password, which the new member of staff must change at first sign-in. */
    public StaffId create(StaffId actorId, String username, String displayName, Role role, String initialPassword) {
        String hash = initialPassword == null ? null : hashTemporary(initialPassword);
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "create staff");
            StaffMember member = StaffMember.create(username, displayName, role);
            if (initialPassword != null) {
                PasswordPolicy.check("initialPassword", initialPassword, member.username());
            }
            if (staff.findByUsername(member.username()).isPresent()) {
                throw new BusinessRuleException(
                        BusinessRule.USERNAME_TAKEN, "username " + member.username() + " is already in use");
            }
            staff.insert(member);
            if (hash != null) {
                ports.credentials().setPassword(member.id(), hash, support.now(), true);
            }
            support.audit(
                    actor,
                    AuditAction.STAFF_CREATED,
                    "staff",
                    member.id(),
                    null,
                    Map.of("username", member.username(), "role", role.name()));
            return member.id();
        });
    }

    public void deactivate(StaffId actorId, StaffId target, long expectedVersion) {
        support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "deactivate staff");
            if (actor.id().equals(target)) {
                throw new BusinessRuleException(
                        BusinessRule.SELF_DEACTIVATION, "administrators cannot deactivate their own account");
            }
            StaffMember member = lockExisting(target);
            Versioned.requireVersion("staff member", target, expectedVersion, member.version());
            member.requireActive();
            requireNotManaged(member);
            long patients = admissions.countActiveAttendedBy(target);
            if (patients > 0) {
                throw new BusinessRuleException(
                        BusinessRule.STAFF_HAS_ACTIVE_PATIENTS,
                        member.username() + " is attending " + patients
                                + " admitted patient(s); hand them over to another doctor first");
            }
            staff.update(member.deactivate());
            int ended = ports.sessions().endAllSessions(target);
            support.audit(
                    actor,
                    AuditAction.STAFF_DEACTIVATED,
                    "staff",
                    target,
                    null,
                    Map.of("username", member.username(), "sessionsEnded", String.valueOf(ended)));
            return null;
        });
    }

    public void assignToWard(StaffId actorId, StaffId target, long expectedVersion, WardId wardId) {
        support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "assign staff to wards");
            Ward ward = wards.findWard(wardId).orElseThrow(() -> new NotFoundException("ward", wardId));
            if (!ward.active()) {
                throw new BusinessRuleException(BusinessRule.WARD_INACTIVE, "ward " + ward.code() + " is closed");
            }
            StaffMember member = lockExisting(target);
            Versioned.requireVersion("staff member", target, expectedVersion, member.version());
            staff.update(member.assignTo(wardId));
            support.audit(
                    actor,
                    AuditAction.STAFF_ASSIGNED_TO_WARD,
                    "staff",
                    target,
                    null,
                    Map.of("username", member.username(), "ward", ward.code()));
            return null;
        });
    }

    public void unassignFromWard(StaffId actorId, StaffId target, long expectedVersion, WardId wardId) {
        support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "assign staff to wards");
            Ward ward = wards.findWard(wardId).orElseThrow(() -> new NotFoundException("ward", wardId));
            StaffMember member = lockExisting(target);
            Versioned.requireVersion("staff member", target, expectedVersion, member.version());
            staff.update(member.unassignFrom(wardId));
            support.audit(
                    actor,
                    AuditAction.STAFF_UNASSIGNED_FROM_WARD,
                    "staff",
                    target,
                    null,
                    Map.of("username", member.username(), "ward", ward.code()));
            return null;
        });
    }

    /**
     * Sets a temporary password for another member of staff (who forgot theirs, or never had one). Their sessions
     * end, their sign-in attempt counters are cleared, and they must choose a new password at the next sign-in.
     */
    public void resetPassword(StaffId actorId, StaffId target, String temporaryPassword) {
        String hash = hashTemporary(temporaryPassword);
        support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "reset passwords");
            if (actor.id().equals(target)) {
                throw new BusinessRuleException(
                        BusinessRule.SELF_PASSWORD_RESET, "change your own password with your current one instead");
            }
            StaffMember member = lockExisting(target);
            member.requireActive();
            requireNotManaged(member);
            PasswordPolicy.check("temporaryPassword", temporaryPassword, member.username());
            ports.credentials().setPassword(target, hash, support.now(), true);
            int ended = ports.sessions().endAllSessions(target);
            ports.throttle().clear(ThrottleKeys.userKey(member.username()));
            support.audit(
                    actor,
                    AuditAction.PASSWORD_RESET,
                    "staff",
                    target,
                    null,
                    Map.of("username", member.username(), "sessionsEnded", String.valueOf(ended)));
            return null;
        });
    }

    /** Active doctors, for choosing an attending doctor. Names only. */
    public List<StaffMember> activeDoctors(StaffId actorId) {
        return support.execute(
                actorId,
                actor -> staff.all().stream()
                        .filter(StaffMember::isActiveDoctor)
                        .sorted(java.util.Comparator.comparing(StaffMember::displayName))
                        .toList());
    }

    /**
     * Creates the first administrator of a new deployment, from settings given once at startup. Does nothing if an
     * active administrator already exists, so leaving the settings in place is harmless. The password is temporary,
     * like any other an administrator sets: it must be replaced at the first sign-in.
     *
     * @return the new administrator, or empty when one already existed
     */
    public java.util.Optional<StaffId> bootstrapAdministrator(String username, String temporaryPassword) {
        String hash = hashTemporary(temporaryPassword);
        return support.inTransaction(() -> {
            boolean present = staff.all().stream().anyMatch(m -> m.active() && m.role() == Role.ADMIN);
            if (present) {
                return java.util.Optional.<StaffId>empty();
            }
            StaffMember member = StaffMember.create(username, "Administrator", Role.ADMIN);
            PasswordPolicy.check("password", temporaryPassword, member.username());
            if (staff.findByUsername(member.username()).isPresent()) {
                throw new BusinessRuleException(
                        BusinessRule.USERNAME_TAKEN, "username " + member.username() + " is already in use");
            }
            staff.insert(member);
            ports.credentials().setPassword(member.id(), hash, support.now(), true);
            support.audit(
                    member.id(),
                    AuditAction.STAFF_CREATED,
                    "staff",
                    member.id(),
                    null,
                    Map.of("username", member.username(), "role", Role.ADMIN.name(), "bootstrap", "true"));
            return java.util.Optional.of(member.id());
        });
    }

    public List<StaffMember> list(StaffId actorId) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "list staff");
            return staff.all();
        });
    }

    /** Checks the policy that needs no username first, so an over-long password never reaches the hasher. */
    private String hashTemporary(String password) {
        PasswordPolicy.check("password", password, null);
        return ports.hasher().hash(password);
    }

    private void requireNotManaged(StaffMember member) {
        if (ports.credentials()
                .findByStaff(member.id())
                .filter(Credential::systemManaged)
                .isPresent()) {
            throw new BusinessRuleException(
                    BusinessRule.ACCOUNT_MANAGED_BY_ENVIRONMENT,
                    member.username() + " is a demonstration account; it is reset by the environment");
        }
    }

    private StaffMember lockExisting(StaffId id) {
        staff.findById(id).orElseThrow(() -> new NotFoundException("staff member", id));
        return staff.lock(id);
    }
}
