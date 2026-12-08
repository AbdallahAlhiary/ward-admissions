package io.github.abdallahalhiary.wardadmissions.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import io.github.abdallahalhiary.wardadmissions.support.TestDatabase;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The application's database role (V3) can do what the services need and nothing more. Every service test already
 * runs as this role, which shows the grants are sufficient; these tests show they are not excessive.
 */
class DatabasePrivilegesTest {

    static final String INSUFFICIENT_PRIVILEGE = "42501";

    final Hospital h = new Hospital();

    @ParameterizedTest
    @ValueSource(
            strings = {
                "update audit_event set action = 'PATIENT_REGISTERED'",
                "delete from audit_event",
                "truncate audit_event",
                "delete from patient",
                "delete from admission",
                "delete from bed_stay",
                "delete from procedure_order",
                "delete from staff_credential",
                "delete from staff_member",
                "drop table patient",
                "alter table patient add column note text",
                "create table scratch (x int)",
                "delete from flyway_schema_history",
                "update system_setting set setting_value = 'x'",
                "create role intruder login",
            })
    void theApplicationRoleCannot(String statement) {
        assertThatThrownBy(() -> runAsApp(statement))
                .isInstanceOfSatisfying(
                        SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(INSUFFICIENT_PRIVILEGE));
    }

    @Test
    void everyApplicationTableIsReadableByTheApplicationRole() {
        List<String> missing =
                h.database.ownerJdbc().sql("""
                        select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
                         where n.nspname = 'public' and c.relkind = 'r'
                           and not has_table_privilege('ward_app', c.oid, 'SELECT')
                         order by 1""").query(String.class).list();
        assertThat(missing)
                .as("a new table needs explicit grants in its migration")
                .isEmpty();
    }

    @Test
    void onlyAssignmentsSessionsAndShortLivedKeysCanBeDeleted() {
        List<String> deletable =
                h.database.ownerJdbc().sql("""
                        select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
                         where n.nspname = 'public' and c.relkind = 'r'
                           and has_table_privilege('ward_app', c.oid, 'DELETE')
                         order by 1""").query(String.class).list();
        assertThat(deletable)
                .containsExactly(
                        "idempotency_record",
                        "login_throttle",
                        "spring_session",
                        "spring_session_attributes",
                        "staff_ward");
    }

    @Test
    void theApplicationRoleIsNotASuperuserAndOwnsNothing() {
        assertThat(h.database
                        .ownerJdbc()
                        .sql("""
                                select r.rolsuper or r.rolcreaterole or r.rolcreatedb or r.rolbypassrls
                                  from pg_roles r where r.rolname = ?""")
                        .param(TestDatabase.APP_USER)
                        .query(Boolean.class)
                        .single())
                .isFalse();
        assertThat(h.database
                        .ownerJdbc()
                        .sql(
                                "select count(*) from pg_class where relowner = (select oid from pg_roles where rolname = ?)")
                        .param(TestDatabase.APP_USER)
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    void runAsApp(String sql) throws SQLException {
        try (Connection c = h.database.appDataSource().getConnection();
                Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }
}
