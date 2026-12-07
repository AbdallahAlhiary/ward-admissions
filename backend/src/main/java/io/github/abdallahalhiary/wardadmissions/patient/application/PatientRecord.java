package io.github.abdallahalhiary.wardadmissions.patient.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import java.util.List;

/** A patient's admissions (newest first) and procedure orders, for staff with record access. */
public record PatientRecord(Patient patient, List<Admission> admissions, List<ProcedureOrder> procedures) {}
