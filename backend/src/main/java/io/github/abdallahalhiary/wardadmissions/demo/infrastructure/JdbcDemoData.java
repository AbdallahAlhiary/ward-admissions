package io.github.abdallahalhiary.wardadmissions.demo.infrastructure;

import io.github.abdallahalhiary.wardadmissions.demo.application.DemoData;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Calls the database's own {@code demo_reset()}, which exists only on demo databases. */
public final class JdbcDemoData implements DemoData {

    private final JdbcClient jdbc;

    public JdbcDemoData(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void wipe() {
        jdbc.sql("select demo_reset()").query().singleValue();
    }

    @Override
    public boolean empty() {
        return jdbc.sql("select not exists (select 1 from staff_member)")
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<Instant> lastReset() {
        return jdbc.sql("select max(occurred_at) from audit_event where action = 'DEMO_RESET'")
                .query(OffsetDateTime.class)
                .optional()
                .map(OffsetDateTime::toInstant);
    }
}
