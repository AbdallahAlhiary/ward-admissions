package io.github.abdallahalhiary.wardadmissions.admission.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientSummary;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.shared.application.Directory;
import java.util.List;

/** One admission with its patient's demographics, its procedure orders, and display names for what it mentions. */
public record AdmissionDetails(
        Admission admission, PatientSummary patient, List<ProcedureOrder> procedures, Directory.Labels labels) {}
