package io.github.abdallahalhiary.wardadmissions.support;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.abdallahalhiary.wardadmissions.PostgresTestcontainer;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.sql.Array;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One PostgreSQL 18 container per test JVM, migrated once with the real Flyway migrations. Services under test
 * connect as {@link #APP_USER}, a login role inside {@code ward_app}, so every service test also proves the
 * application works with the least-privilege grants of V3 and nothing more. Resetting between tests uses the owner
 * connection.
 *
 * <p>The application pool uses the same session settings as production (lock and statement timeouts, UTC).
 */
public final class TestDatabase {

    public static final String APP_USER = "ward_api_test";
    private static final String APP_PASSWORD = "test-only-" + UUID.randomUUID();

    /** Same as spring.datasource.hikari.connection-init-sql in application.yml. */
    public static final String SESSION_SETTINGS = "set lock_timeout = '5s'; set statement_timeout = '15s'; "
            + "set idle_in_transaction_session_timeout = '30s'; set timezone = 'UTC'";

    /** What the test "proxy" sends; the API refuses requests without it, as in production. */
    public static final String PROXY_SECRET = "test-proxy-secret-" + UUID.randomUUID();

    private static TestDatabase instance;

    public final PostgreSQLContainer container;
    public final HikariDataSource app;
    public final HikariDataSource owner;
    private final JdbcClient ownerJdbc;
    private boolean demoCreated;

    private TestDatabase() {
        container = new PostgreSQLContainer(PostgresTestcontainer.IMAGE);
        container.start();
        owner = pool(container.getUsername(), container.getPassword(), 2);
        Flyway.configure().dataSource(owner).load().migrate();
        ownerJdbc = JdbcClient.create(owner);
        ownerJdbc
                .sql("create role " + APP_USER + " login password '" + APP_PASSWORD + "' in role ward_app")
                .update();
        app = pool(APP_USER, APP_PASSWORD, 40);
    }

    public static synchronized TestDatabase get() {
        if (instance == null) {
            instance = new TestDatabase();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                instance.app.close();
                instance.owner.close();
            }));
        }
        return instance;
    }

    private HikariDataSource pool(String user, String password, int size) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(container.getJdbcUrl());
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(size);
        config.setMinimumIdle(0);
        config.setConnectionInitSql(SESSION_SETTINGS);
        return new HikariDataSource(config);
    }

    /** Properties that point a Spring Boot application at this database: pool as the app role, Flyway as owner. */
    public java.util.Map<String, Object> springProperties() {
        return java.util.Map.of(
                "spring.datasource.url",
                container.getJdbcUrl(),
                "spring.datasource.username",
                APP_USER,
                "spring.datasource.password",
                APP_PASSWORD,
                "spring.flyway.user",
                container.getUsername(),
                "spring.flyway.password",
                container.getPassword(),
                "ward-admissions.security.proxy.shared-secret",
                PROXY_SECRET);
    }

    /**
     * Like {@link #springProperties()}, but for a second database in the same container that only the demo profile
     * uses. A demo database carries the extra demo_reset() migration, which a normal deployment refuses to start
     * against, so it must not be the shared one.
     */
    public synchronized Map<String, Object> demoSpringProperties() {
        if (!demoCreated) {
            ownerJdbc.sql("create database ward_demo").update();
            demoCreated = true;
        }
        Map<String, Object> properties = new LinkedHashMap<>(springProperties());
        properties.put(
                "spring.datasource.url",
                container.getJdbcUrl().replace("/" + container.getDatabaseName(), "/ward_demo"));
        return properties;
    }

    public DataSource appDataSource() {
        return app;
    }

    /** Empties every table (bypassing the audit trail's no-truncate trigger) and restarts the hospital numbers. */
    public void reset() {
        ownerJdbc.sql("""
                        set session_replication_role = replica;
                        truncate procedure_order, bed_stay, admission, patient, bed, room, staff_ward, ward,
                                 staff_credential, staff_member, procedure_type, idempotency_record, audit_event,
                                 login_throttle, spring_session, spring_session_attributes restart identity;
                        alter sequence hospital_number_seq restart;
                        set session_replication_role = origin""").update();
    }

    public JdbcClient ownerJdbc() {
        return ownerJdbc;
    }

    /** The whole audit trail in write order, read as the owner so tests see exactly what was committed. */
    public List<AuditEvent> auditTrail() {
        return ownerJdbc
                .sql("""
                        select id, occurred_at, actor_id, action, subject_type, subject_id, patient_id,
                               array(select key from jsonb_each_text(details) order by key) as k,
                               array(select value from jsonb_each_text(details) order by key) as v
                          from audit_event order by seq""")
                .query((rs, row) -> {
                    String[] keys = strings(rs.getArray("k"));
                    String[] values = strings(rs.getArray("v"));
                    Map<String, String> details = new LinkedHashMap<>();
                    for (int i = 0; i < keys.length; i++) {
                        details.put(keys[i], values[i]);
                    }
                    UUID patient = rs.getObject("patient_id", UUID.class);
                    return new AuditEvent(
                            rs.getObject("id", UUID.class),
                            rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                            new StaffId(rs.getObject("actor_id", UUID.class)),
                            AuditAction.valueOf(rs.getString("action")),
                            rs.getString("subject_type"),
                            rs.getString("subject_id"),
                            patient == null ? null : new PatientId(patient),
                            details);
                })
                .list();
    }

    private static String[] strings(Array array) throws java.sql.SQLException {
        return array == null ? new String[0] : (String[]) array.getArray();
    }
}
