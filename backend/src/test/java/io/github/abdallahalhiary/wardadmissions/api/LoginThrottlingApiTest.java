package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Brute-force protection: limits per username and address, per username, per address; counted in PostgreSQL. */
class LoginThrottlingApiTest extends ApiTest {

    @Test
    void afterFiveFailuresFromOneAddressEvenTheRightPasswordWaitsButOtherAddressesStillWork() {
        ApiClient attacker = browser().from("198.51.100.7");
        for (int i = 0; i < 5; i++) {
            attacker.login("l.saleh", "guess " + i).expect(401);
        }
        ApiClient.Response throttled = attacker.login("l.saleh", PASSWORD);
        assertThat(throttled.status()).isEqualTo(429);
        assertThat(throttled.code()).isEqualTo("LOGIN_THROTTLED");
        assertThat(Integer.parseInt(throttled.header("Retry-After"))).isBetween(1, 900);

        // The nurse at her own workstation is not locked out by someone else's guesses.
        browser().from("203.0.113.50").login("l.saleh", PASSWORD).expect(200);
        assertThat(count(AuditAction.LOGIN_THROTTLED)).isEqualTo(1);
    }

    @Test
    void twentyFailuresFromAnywhereLockTheAccountForTheWindow() {
        for (int i = 0; i < 20; i++) {
            browser().from("198.51.100." + (i + 1)).login("r.haddad", "guess").expect(401);
        }
        assertThat(browser().from("203.0.113.99").login("r.haddad", PASSWORD).status())
                .isEqualTo(429);
        // An administrator's password reset clears the lock.
        admin().post("/api/v1/staff/" + h.drHaddad + "/password-reset", Map.of("temporaryPassword", "Reset-by-admin-1"))
                .expect(204);
        browser().from("203.0.113.99").login("r.haddad", "Reset-by-admin-1").expect(200);
    }

    @Test
    void oneAddressTryingManyUsernamesIsStoppedAfterFifty() {
        ApiClient sprayer = browser().from("198.51.100.200");
        for (int i = 0; i < 50; i++) {
            sprayer.login("user" + i, "Summer2026!").expect(401);
        }
        assertThat(sprayer.login("l.saleh", PASSWORD).status()).isEqualTo(429);
    }

    @Test
    void aSuccessfulSignInClearsTheCountForThatUsernameAndAddress() {
        ApiClient nurse = browser();
        for (int i = 0; i < 4; i++) {
            nurse.login("l.saleh", "typo " + i).expect(401);
        }
        nurse.login("l.saleh", PASSWORD).expect(200);
        for (int i = 0; i < 4; i++) {
            nurse.login("l.saleh", "typo " + i).expect(401);
        }
        nurse.login("l.saleh", PASSWORD).expect(200);
    }

    @Test
    void parallelGuessesCannotSlipPastTheLimit() throws Exception {
        int attempts = 30;
        List<ApiClient> clients = IntStream.range(0, attempts)
                .mapToObj(i -> {
                    ApiClient c = browser().from("198.51.100.77");
                    c.get("/api/v1/auth/csrf").expect(204);
                    return c;
                })
                .toList();
        List<Integer> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(attempts)) {
            List<Future<Integer>> results = clients.stream()
                    .map(c -> pool.submit(() -> c.post(
                                    "/api/v1/auth/login", Map.of("username", "k.odeh", "password", "parallel guess"))
                            .status()))
                    .toList();
            for (Future<Integer> f : results) {
                statuses.add(f.get());
            }
        }
        // Exactly five attempts reached the password check; the rest were refused before it.
        assertThat(statuses.stream().filter(s -> s == 401).count()).isEqualTo(5);
        assertThat(statuses.stream().filter(s -> s == 429).count()).isEqualTo(attempts - 5);
        assertThat(count(AuditAction.LOGIN_FAILED)).isEqualTo(5);
    }

    @Test
    void forwardedForHeadersFromTheClientDoNotChangeTheCountedAddress() {
        ApiClient attacker = browser().from("198.51.100.8");
        for (int i = 0; i < 5; i++) {
            attacker.get("/api/v1/auth/csrf").expect(204);
            attacker.post(
                            "/api/v1/auth/login",
                            Map.of("username", "l.saleh", "password", "guess"),
                            "X-Forwarded-For",
                            "192.0.2." + i,
                            "X-Real-IP",
                            "192.0.2." + i)
                    .expect(401);
        }
        assertThat(attacker.login("l.saleh", PASSWORD).status()).isEqualTo(429);
    }

    @Test
    void countersStoreOnlyHashesNeverWhatWasTyped() {
        browser().login("someone's password typed as a username", "x").expect(401);
        List<String> keys = h.database
                .ownerJdbc()
                .sql("select throttle_key from login_throttle")
                .query(String.class)
                .list();
        assertThat(keys).hasSize(3).allMatch(k -> k.matches("[0-9a-f]{64}"));
        assertThat(h.database.auditTrail().toString()).doesNotContain("typed as a username");
    }

    private long count(AuditAction action) {
        return h.database.auditTrail().stream()
                .filter(e -> e.action() == action)
                .count();
    }
}
