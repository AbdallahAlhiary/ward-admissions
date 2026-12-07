package io.github.abdallahalhiary.wardadmissions.procedure.application;

import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import java.time.Instant;

/** @param dueAt when it should be done; {@code null} means now */
public record OrderProcedure(
        AdmissionId admissionId, String code, Priority priority, Instant dueAt, String instructions) {}
