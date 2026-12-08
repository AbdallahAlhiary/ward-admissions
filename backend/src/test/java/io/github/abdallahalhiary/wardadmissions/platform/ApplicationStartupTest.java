package io.github.abdallahalhiary.wardadmissions.platform;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

class ApplicationStartupTest extends ApiTest {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void migrationsRunAgainstPostgres18() {
        Integer applied = jdbc.sql("select count(*) from flyway_schema_history where success")
                .query(Integer.class)
                .single();
        assertThat(applied).isGreaterThanOrEqualTo(4);
        assertThat(jdbc.sql("show server_version").query(String.class).single()).startsWith("18.");
    }

    @Test
    void healthIsPublicWithoutTheProxySecretAndShowsNoDetails() {
        ApiClient direct = browser().withoutProxySecret();
        ApiClient.Response health = direct.get("/actuator/health").expect(200);
        assertThat(health.json().path("status").asString()).isEqualTo("UP");
        assertThat(health.json().has("components")).isFalse();
        direct.get("/actuator/health/readiness").expect(200);
        direct.get("/actuator/health/liveness").expect(200);
    }

    @Test
    void securityHeadersAreSet() {
        ApiClient.Response response = browser().get("/actuator/health");
        assertThat(response.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.header("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.header("Content-Security-Policy")).isEqualTo("default-src 'none'; frame-ancestors 'none'");
        assertThat(response.header("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(response.header("Cache-Control")).contains("no-store");
    }

    @Test
    void noDefaultInMemoryUserIsCreated(@Autowired ApplicationContext context) {
        assertThat(context.getBeanNamesForType(InMemoryUserDetailsManager.class))
                .isEmpty();
    }

    @Test
    void passwordsAreHashedWithAnIdentifiedAlgorithm() {
        String hash = passwordEncoder.encode("not-a-real-password");

        assertThat(hash).startsWith("{bcrypt}");
        assertThat(passwordEncoder.matches("not-a-real-password", hash)).isTrue();
        assertThat(passwordEncoder.matches("wrong", hash)).isFalse();
    }

    @Test
    void actuatorEndpointsOtherThanHealthAreNotExposed() {
        ApiClient admin = admin();
        for (String path : new String[] {"/actuator/env", "/actuator/beans", "/actuator/sessions", "/actuator"}) {
            assertThat(admin.get(path).status()).as(path).isIn(404);
        }
    }
}
