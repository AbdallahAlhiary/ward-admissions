package io.github.abdallahalhiary.wardadmissions.access.application;

import io.github.abdallahalhiary.wardadmissions.access.domain.CareContext;
import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.domain.AccessDeniedException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffMember;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Applies {@link ClinicalAccessPolicy} to stored data and turns a refusal into {@link AccessDeniedException}. */
public final class CareAccess {

    private final AdmissionRepository admissions;

    public CareAccess(AdmissionRepository admissions) {
        this.admissions = admissions;
    }

    public void requirePatientRecord(StaffMember staff, PatientId patient, String action) {
        CareContext care = CareContext.of(admissions.findByPatient(patient));
        if (!ClinicalAccessPolicy.canViewRecord(staff, care)) {
            throw new AccessDeniedException(action, "patient", patient, patient.value());
        }
    }

    public boolean canViewPatientRecord(StaffMember staff, PatientId patient) {
        return ClinicalAccessPolicy.canViewRecord(staff, CareContext.of(admissions.findByPatient(patient)));
    }

    /**
     * Checks a policy rule against one admission (its current ward and attending doctor). A change to a discharged
     * admission by someone who may still read it fails with {@code ADMISSION_NOT_ACTIVE}, which tells them what
     * happened; anyone else is simply denied.
     */
    public void require(
            StaffMember staff, Admission admission, BiPredicate<StaffMember, CareContext> rule, String action) {
        CareContext care = CareContext.of(admission);
        if (!admission.isActive() && ClinicalAccessPolicy.canViewRecord(staff, care)) {
            admission.requireActive();
        }
        if (!rule.test(staff, care)) {
            throw new AccessDeniedException(
                    action, "admission", admission.id(), admission.patientId().value());
        }
    }

    public static void requireRole(StaffMember staff, Predicate<StaffMember> rule, String action) {
        if (!rule.test(staff)) {
            throw AccessDeniedException.forAction(action);
        }
    }
}
