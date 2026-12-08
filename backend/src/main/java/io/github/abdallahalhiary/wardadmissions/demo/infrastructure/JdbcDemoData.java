package io.github.abdallahalhiary.wardadmissions.demo.infrastructure;

import io.github.abdallahalhiary.wardadmissions.demo.application.DemoData;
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
}
