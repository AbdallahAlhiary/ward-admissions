package io.github.abdallahalhiary.wardadmissions.auth.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.uuid;

import io.github.abdallahalhiary.wardadmissions.auth.application.Credential;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialStore;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The only class that reads or writes {@code staff_credential}. */
public final class JdbcCredentialStore implements CredentialStore {

    private static final String SELECT = """
            select s.id, s.username, s.display_name, s.role, s.active,
                   c.password_hash, coalesce(c.must_change, false) as must_change,
                   coalesce(c.system_managed, false) as system_managed
              from staff_member s left join staff_credential c on c.staff_id = s.id
            """;

    private final JdbcClient jdbc;

    public JdbcCredentialStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Credential> findByUsername(String username) {
        return jdbc.sql(SELECT + " where s.username = ?")
                .param(username)
                .query(JdbcCredentialStore::map)
                .optional();
    }

    @Override
    public Optional<Credential> findByStaff(StaffId staffId) {
        return jdbc.sql(SELECT + " where s.id = ?")
                .param(staffId.value())
                .query(JdbcCredentialStore::map)
                .optional();
    }

    @Override
    public void setPassword(StaffId staffId, String passwordHash, Instant changedAt, boolean mustChange) {
        jdbc.sql("""
                        insert into staff_credential (staff_id, password_hash, changed_at, must_change)
                        values (?, ?, ?, ?)
                        on conflict (staff_id) do update
                           set password_hash = excluded.password_hash, changed_at = excluded.changed_at,
                               must_change = excluded.must_change""")
                .params(staffId.value(), passwordHash, utc(changedAt), mustChange)
                .update();
    }

    @Override
    public void markSystemManaged(StaffId staffId) {
        int updated = jdbc.sql("update staff_credential set system_managed = true where staff_id = ?")
                .param(staffId.value())
                .update();
        if (updated != 1) {
            throw new IllegalStateException("set a password before marking an account system-managed");
        }
    }

    private static Credential map(ResultSet rs, int row) throws SQLException {
        return new Credential(
                new StaffId(uuid(rs, "id")),
                rs.getString("username"),
                rs.getString("display_name"),
                Role.valueOf(rs.getString("role")),
                rs.getBoolean("active"),
                rs.getString("password_hash"),
                rs.getBoolean("must_change"),
                rs.getBoolean("system_managed"));
    }
}
