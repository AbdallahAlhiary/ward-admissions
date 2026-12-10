package io.github.abdallahalhiary.wardadmissions.access.domain;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.ward.domain.WardId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the access policy needs to know about one patient: where they are now and which doctors have been responsible
 * for them. Built from the patient's admissions, inside the transaction that acts on them.
 */
public record CareContext(
        Optional<WardId> currentWard, Optional<StaffId> currentAttending, Set<StaffId> attendingEver) {

    public static CareContext of(List<Admission> admissions) {
        Optional<Admission> active =
                admissions.stream().filter(Admission::isActive).findFirst();
        return new CareContext(
                active.map(Admission::currentWard),
                active.map(Admission::attendingDoctorId),
                admissions.stream().map(Admission::attendingDoctorId).collect(Collectors.toUnmodifiableSet()));
    }

    /** No admission at all, past or present: the patient is only on the register. */
    public boolean neverAdmitted() {
        return attendingEver.isEmpty();
    }

    public static CareContext of(Admission admission) {
        return new CareContext(
                Optional.ofNullable(admission.currentWard()),
                admission.isActive() ? Optional.of(admission.attendingDoctorId()) : Optional.empty(),
                Set.of(admission.attendingDoctorId()));
    }
}
