package io.github.abdallahalhiary.wardadmissions.staff.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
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

/** Staff accounts and ward assignments. Administrators only. Credentials are added with authentication in Stage 3. */
public final class StaffAdministrationService {

    private final UseCaseSupport support;
    private final StaffRepository staff;
    private final WardRepository wards;
    private final AdmissionRepository admissions;

    public StaffAdministrationService(
            UseCaseSupport support, StaffRepository staff, WardRepository wards, AdmissionRepository admissions) {
        this.support = support;
        this.staff = staff;
        this.wards = wards;
        this.admissions = admissions;
    }

    public StaffId create(StaffId actorId, String username, String displayName, Role role) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "create staff");
            StaffMember member = StaffMember.create(username, displayName, role);
            if (staff.findByUsername(member.username()).isPresent()) {
                throw new BusinessRuleException(
                        BusinessRule.USERNAME_TAKEN, "username " + member.username() + " is already in use");
            }
            staff.insert(member);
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
            long patients = admissions.countActiveAttendedBy(target);
            if (patients > 0) {
                throw new BusinessRuleException(
                        BusinessRule.STAFF_HAS_ACTIVE_PATIENTS,
                        member.username() + " is attending " + patients
                                + " admitted patient(s); hand them over to another doctor first");
            }
            staff.update(member.deactivate());
            support.audit(
                    actor, AuditAction.STAFF_DEACTIVATED, "staff", target, null, Map.of("username", member.username()));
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

    public List<StaffMember> list(StaffId actorId) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "list staff");
            return staff.all();
        });
    }

    private StaffMember lockExisting(StaffId id) {
        staff.findById(id).orElseThrow(() -> new NotFoundException("staff member", id));
        return staff.lock(id);
    }
}
