package io.github.abdallahalhiary.wardadmissions.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.abdallahalhiary.wardadmissions.PostgresTestcontainer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestcontainer.class)
class ApplicationStartupTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void migrationsRunAgainstPostgres() {
        Integer applied = jdbc.sql("select count(*) from flyway_schema_history where success")
                .query(Integer.class)
                .single();
        String version = jdbc.sql("show server_version").query(String.class).single();

        assertThat(applied).isGreaterThanOrEqualTo(1);
        assertThat(version).startsWith("18.");
        assertThat(jdbc.sql("select count(*) from system_setting")
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void healthIsPublicAndReportsUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }

    @Test
    void everythingElseRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/admissions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void stateChangingRequestsWithoutCsrfTokenAreRejected() throws Exception {
        mvc.perform(post("/api/v1/admissions")).andExpect(status().isForbidden());
    }

    @Test
    void securityHeadersAreSet() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'"));
    }

    @Test
    void noDefaultInMemoryUserIsCreated(@Autowired org.springframework.context.ApplicationContext context) {
        assertThat(context.getBeanNamesForType(
                        org.springframework.security.provisioning.InMemoryUserDetailsManager.class))
                .isEmpty();
    }

    @Test
    void passwordsAreHashedWithAnIdentifiedAlgorithm() {
        String hash = passwordEncoder.encode("not-a-real-password");

        assertThat(hash).startsWith("{bcrypt}");
        assertThat(passwordEncoder.matches("not-a-real-password", hash)).isTrue();
        assertThat(passwordEncoder.matches("wrong", hash)).isFalse();
    }
}
