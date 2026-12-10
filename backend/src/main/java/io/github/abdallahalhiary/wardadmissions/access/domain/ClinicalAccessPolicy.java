package io.github.abdallahalhiary.wardadmissions.access.domain;

import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;

/**
 * Who may see and act on a patient's clinical record. One place, plain rules, tested as a table.
 *
 * <ul>
 *   <li><b>Administrators</b> never see clinical records. They run staff, wards, beds and the catalogue, and see
 *       occupancy as numbers.
 *   <li><b>Doctors</b> see a patient's record while the patient is on a ward the doctor is assigned to, and for any
 *       patient they are or were the attending doctor of. They change the care plan (extend, change attending,
 *       discharge, order procedures) only for a patient currently admitted under them or on their ward.
 *   <li><b>Nurses</b> see the record of a patient currently on one of their wards, carry out and record procedures
 *       there, and move patients between beds. Once the patient is discharged or moves to another ward, the nurse's
 *       access ends.
 * </ul>
 *
 * Any doctor or nurse can find a patient by name or hospital number to register or admit them; search returns
 * demographics only. A patient who has never been admitted has no clinical record, and any doctor or nurse may open
 * and correct their registration.
 *
 * <p>The staff member passed in is always loaded from the database by the id in the session, so a deactivated account
 * or a changed role or ward assignment takes effect on the next request.
 */
public final class ClinicalAccessPolicy {

    private ClinicalAccessPolicy() {}

    public static boolean canViewRecord(StaffMember staff, CareContext care) {
        if (!staff.active()) {
            return false;
        }
        if (care.neverAdmitted()) {
            // Registered but never admitted: no clinical record and no care team yet, only the demographics every
            // clinician can already find by search. Any doctor or nurse may open it, so a registration mistake can be
            // corrected by whoever notices it.
            return staff.role().isClinical();
        }
        return switch (staff.role()) {
            case ADMIN -> false;
            case DOCTOR -> care.attendingEver().contains(staff.id()) || onCurrentWard(staff, care);
            case NURSE -> onCurrentWard(staff, care);
        };
    }

    /** Extend the stay, change the attending doctor, discharge, order or cancel procedures. */
    public static boolean canDirectCare(StaffMember staff, CareContext care) {
        return staff.active()
                && staff.role() == Role.DOCTOR
                && (care.currentAttending().filter(staff.id()::equals).isPresent() || onCurrentWard(staff, care));
    }

    /** Move the patient to another bed. */
    public static boolean canTransfer(StaffMember staff, CareContext care) {
        return canDirectCare(staff, care)
                || (staff.active() && staff.role() == Role.NURSE && onCurrentWard(staff, care));
    }

    /** Record a procedure as done. */
    public static boolean canPerformProcedures(StaffMember staff, CareContext care) {
        return staff.active()
                && staff.role().isClinical()
                && (onCurrentWard(staff, care) || canDirectCare(staff, care));
    }

    /** Admit a patient. The admitting doctor need not be the attending doctor. */
    public static boolean canAdmit(StaffMember staff) {
        return staff.isActiveDoctor();
    }

    public static boolean canRegisterAndSearchPatients(StaffMember staff) {
        return staff.active() && staff.role().isClinical();
    }

    public static boolean canAdminister(StaffMember staff) {
        return staff.active() && staff.role() == Role.ADMIN;
    }

    /** Take a bed out of service or back: administrators, and nurses on that bed's ward. */
    public static boolean canManageBed(
            StaffMember staff, io.github.abdallahalhiary.wardadmissions.ward.domain.WardId ward) {
        return canAdminister(staff) || (staff.active() && staff.role() == Role.NURSE && staff.worksOn(ward));
    }

    private static boolean onCurrentWard(StaffMember staff, CareContext care) {
        return care.currentWard().filter(staff::worksOn).isPresent();
    }
}
