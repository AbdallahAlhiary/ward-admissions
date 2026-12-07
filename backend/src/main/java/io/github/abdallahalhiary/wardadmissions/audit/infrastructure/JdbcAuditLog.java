package io.github.abdallahalhiary.wardadmissions.audit.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.instant;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The audit trail in {@code audit_event}. Details go in as two text arrays that PostgreSQL turns into a JSON object
 * ({@code jsonb_object}), so no JSON is assembled by string concatenation here. Events read back in the order they were
 * written ({@code seq}, an identity column), which also orders several events of one transaction that share a time.
 */
public final class JdbcAuditLog implements AuditLog {

    private static final String SELECT = """
            select id, occurred_at, actor_id, action, subject_type, subject_id, patient_id,
                   array(select key from jsonb_each_text(details) order by key) as detail_keys,
                   array(select value from jsonb_each_text(details) order by key) as detail_values
              from audit_event""";

    private final JdbcClient jdbc;

    public JdbcAuditLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void append(AuditEvent e) {
        String[] keys = e.details().keySet().toArray(String[]::new);
        String[] values = e.details().values().toArray(String[]::new);
        jdbc.sql("""
                        insert into audit_event (id, occurred_at, actor_id, action, subject_type, subject_id, patient_id,
                                                 details)
                        values (?, ?, ?, ?, ?, ?, ?, jsonb_object(?::text[], ?::text[]))""")
                .params(
                        e.id(),
                        utc(e.occurredAt()),
                        e.actorId().value(),
                        e.action().name(),
                        e.subjectType(),
                        e.subjectId(),
                        e.patientId() == null ? null : e.patientId().value(),
                        keys,
                        values)
                .update();
    }

    @Override
    public List<AuditEvent> forPatient(PatientId patientId) {
        return jdbc.sql(SELECT + " where patient_id = ? order by seq")
                .param(patientId.value())
                .query(JdbcAuditLog::map)
                .list();
    }

    @Override
    public List<AuditEvent> forSubject(String subjectType, String subjectId) {
        return jdbc.sql(SELECT + " where subject_type = ? and subject_id = ? order by seq")
                .params(subjectType, subjectId)
                .query(JdbcAuditLog::map)
                .list();
    }

    private static AuditEvent map(ResultSet rs, int row) throws SQLException {
        String[] keys = strings(rs.getArray("detail_keys"));
        String[] values = strings(rs.getArray("detail_values"));
        Map<String, String> details = new LinkedHashMap<>();
        for (int i = 0; i < keys.length; i++) {
            details.put(keys[i], values[i]);
        }
        UUID patient = uuid(rs, "patient_id");
        return new AuditEvent(
                uuid(rs, "id"),
                instant(rs, "occurred_at"),
                new StaffId(uuid(rs, "actor_id")),
                AuditAction.valueOf(rs.getString("action")),
                rs.getString("subject_type"),
                rs.getString("subject_id"),
                patient == null ? null : new PatientId(patient),
                details);
    }

    private static String[] strings(Array array) throws SQLException {
        return array == null ? new String[0] : (String[]) array.getArray();
    }
}
