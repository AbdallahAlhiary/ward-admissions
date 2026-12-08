package io.github.abdallahalhiary.wardadmissions.auth.infrastructure;

import io.github.abdallahalhiary.wardadmissions.auth.application.SessionTerminator;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Deletes Spring Session rows by principal name, which is the staff id (see {@code StaffPrincipal}). Attributes go
 * with them through the foreign key's ON DELETE CASCADE. A request already in flight on a deleted session finishes; the
 * next one finds no session and is unauthenticated.
 */
public final class JdbcSessionTerminator implements SessionTerminator {

    private final JdbcClient jdbc;

    public JdbcSessionTerminator(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public int endAllSessions(StaffId staffId) {
        return jdbc.sql("delete from spring_session where principal_name = ?")
                .param(staffId.toString())
                .update();
    }

    @Override
    public int endOtherSessions(StaffId staffId, String keepSessionId) {
        return jdbc.sql("delete from spring_session where principal_name = ? and session_id <> ?")
                .param(staffId.toString())
                .param(keepSessionId == null ? "" : keepSessionId)
                .update();
    }
}
