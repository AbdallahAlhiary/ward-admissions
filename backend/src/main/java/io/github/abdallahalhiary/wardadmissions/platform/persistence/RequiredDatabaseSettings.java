package io.github.abdallahalhiary.wardadmissions.platform.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;

/**
 * Stops startup with a clear message if the database URL, user or password is not configured.
 *
 * <p>Spring Boot leaves an unresolvable {@code ${DATABASE_PASSWORD}} in place as literal text, so without this check
 * a missing secret would turn into a login attempt with the password "${DATABASE_PASSWORD}", or a misleading "url
 * must start with jdbc". The check runs on the connection details the pool is about to use, whatever supplied them
 * (environment variables, the local profile, or a test container).
 */
public final class RequiredDatabaseSettings implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof JdbcConnectionDetails details) {
            List<String> missing = new ArrayList<>();
            check("DATABASE_URL", details::getJdbcUrl, missing);
            check("DATABASE_USERNAME", details::getUsername, missing);
            check("DATABASE_PASSWORD", details::getPassword, missing);
            if (!missing.isEmpty()) {
                throw new IllegalStateException("Database settings are missing: " + String.join(", ", missing)
                        + ". Set them in the environment, or run with the 'local' profile for the compose database.");
            }
        }
        return bean;
    }

    private static void check(String variable, Supplier<String> value, List<String> missing) {
        String v;
        try {
            v = value.get();
        } catch (RuntimeException e) {
            v = null;
        }
        if (v == null || v.isBlank() || v.contains("${")) {
            missing.add(variable);
        }
    }
}
