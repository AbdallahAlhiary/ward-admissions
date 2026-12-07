package io.github.abdallahalhiary.wardadmissions.procedure.application;

import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import java.time.Instant;

/** One pending procedure on a nurse's worklist, with enough context to find the patient. */
public record WorklistItem(
        ProcedureOrderId orderId,
        long orderVersion,
        String wardCode,
        String bedLabel,
        String patientName,
        String hospitalNumber,
        String procedureCode,
        String procedureName,
        Priority priority,
        Instant dueAt,
        boolean overdue,
        String instructions) {}
