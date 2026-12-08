package io.github.abdallahalhiary.wardadmissions.admission.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientSummary;
import io.github.abdallahalhiary.wardadmissions.shared.application.Directory;

/** A line of the "my patients" list: an active admission the viewer may open. */
public record AdmissionSummary(Admission admission, PatientSummary patient, Directory.Labels labels) {}
