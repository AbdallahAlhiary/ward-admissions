package io.github.abdallahalhiary.wardadmissions.audit.application;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import java.util.List;

/**
 * Append-only audit trail. {@link #append} joins the caller's transaction; if the change rolls back, so does its
 * event. The PostgreSQL table refuses UPDATE and DELETE.
 */
public interface AuditLog {

    void append(AuditEvent event);

    /** Every event about one patient, oldest first. */
    List<AuditEvent> forPatient(PatientId patientId);

    /** Every event about one subject, oldest first. */
    List<AuditEvent> forSubject(String subjectType, String subjectId);

    /** One page of events matching the query, unredacted; {@link AuditService} decides what a reader may see. */
    AuditPage search(AuditQuery query);
}
