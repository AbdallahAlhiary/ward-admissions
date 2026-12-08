package io.github.abdallahalhiary.wardadmissions.audit.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.instant;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.audit.application.AuditEntry;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditPage;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditQuery;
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

    @Override
    public AuditPage search(AuditQuery q) {
        StringBuilder where = new StringBuilder(" where true");
        Map<String, Object> params = new LinkedHashMap<>();
        if (q.action() != null) {
            where.append(" and e.action = :action");
            params.put("action", q.action().name());
        }
        if (q.actor() != null) {
            where.append(" and e.actor_id = :actor");
            params.put("actor", q.actor().value());
        }
        if (q.from() != null) {
            where.append(" and e.occurred_at >= :from");
            params.put("from", utc(q.from()));
        }
        if (q.to() != null) {
            where.append(" and e.occurred_at < :to");
            params.put("to", utc(q.to()));
        }
        long total = jdbc.sql("select count(*) from audit_event e" + where)
                .params(params)
                .query(Long.class)
                .single();
        List<AuditEntry> items = jdbc.sql("""
                        select e.seq, e.occurred_at, e.actor_id, s.username, e.action, e.subject_type, e.subject_id,
                               array(select key from jsonb_each_text(e.details) order by key) as detail_keys,
                               array(select value from jsonb_each_text(e.details) order by key) as detail_values
                          from audit_event e left join staff_member s on s.id = e.actor_id""" + where
                        + " order by e.seq " + (q.newestFirst() ? "desc" : "asc") + " limit :limit offset :offset")
                .params(params)
                .param("limit", q.size())
                .param("offset", (long) q.page() * q.size())
                .query((rs, row) -> {
                    String[] keys = strings(rs.getArray("detail_keys"));
                    String[] values = strings(rs.getArray("detail_values"));
                    Map<String, String> details = new LinkedHashMap<>();
                    for (int i = 0; i < keys.length; i++) {
                        details.put(keys[i], values[i]);
                    }
                    return new AuditEntry(
                            rs.getLong("seq"),
                            instant(rs, "occurred_at"),
                            uuid(rs, "actor_id"),
                            rs.getString("username"),
                            AuditAction.valueOf(rs.getString("action")),
                            rs.getString("subject_type"),
                            rs.getString("subject_id"),
                            details,
                            false);
                })
                .list();
        return new AuditPage(items, q.page(), q.size(), total);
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
