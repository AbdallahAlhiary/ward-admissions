package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * Idle timeout and absolute lifetime, with both shortened to seconds (production: 30 minutes and 12 hours). This
 * class runs its own application context because of the different settings.
 */
@TestPropertySource(properties = {"spring.session.timeout=2s", "ward-admissions.security.session-absolute-lifetime=5s"})
class SessionLifetimeApiTest extends ApiTest {

    @Test
    void anIdleSessionExpires() throws Exception {
        ApiClient nurse = nurseMed();
        nurse.get("/api/v1/auth/me").expect(200);
        Thread.sleep(3_000);
        ApiClient.Response expired = nurse.get("/api/v1/auth/me");
        assertThat(expired.status()).isEqualTo(401);
        assertThat(expired.code()).isEqualTo("AUTHENTICATION_REQUIRED");
    }

    @Test
    void anActiveSessionStillEndsAtItsAbsoluteLifetime() throws Exception {
        ApiClient nurse = nurseMed();
        long deadline = System.nanoTime() + 7_000_000_000L;
        ApiClient.Response last = null;
        while (System.nanoTime() < deadline) {
            last = nurse.get("/api/v1/auth/me");
            if (last.status() != 200) {
                break;
            }
            Thread.sleep(1_000); // always active: never idle for the 2 s timeout
        }
        assertThat(last).isNotNull();
        assertThat(last.status()).isEqualTo(401);
        assertThat(last.code()).isEqualTo("SESSION_EXPIRED");
        assertThat(nurse.get("/api/v1/auth/me").code()).isEqualTo("AUTHENTICATION_REQUIRED");
        assertThat(h.database.auditTrail().stream().filter(e -> e.action() == AuditAction.SESSION_EXPIRED))
                .hasSize(1);
    }
}
