package io.github.abdallahalhiary.wardadmissions.support;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base for tests through the real HTTP API: the whole application on a random port, on the shared PostgreSQL
 * container, connected as the least-privilege role, with production security settings (Secure {@code __Host-}
 * cookie, proxy secret required). All subclasses share one application context.
 *
 * <p>Each test gets a fresh {@link Hospital} (MED with 4 beds, SURG with 2, an administrator, two doctors, two
 * nurses), seeded through the same services the API uses, and every account has the password {@link #PASSWORD}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class ApiTest {

    public static final String PASSWORD = "correct horse battery";
    private static final String PASSWORD_HASH = Hospital.HASHER.hash(PASSWORD);

    @LocalServerPort
    protected int port;

    protected Hospital h;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        TestDatabase.get().springProperties().forEach((key, value) -> registry.add(key, () -> value));
        registry.add("ward-admissions.housekeeping.enabled", () -> "false");
    }

    @BeforeEach
    void freshHospital() {
        // The fixture's clock starts a little in the past so that the API's real clock is always later.
        h = new Hospital(4, 2, Instant.now().minusSeconds(5), MutableClock.HOSPITAL_ZONE);
        h.transactions.run(() -> {
            for (var id : java.util.List.of(h.admin, h.drHaddad, h.drNasser, h.nurseMed, h.nurseSurg)) {
                h.credentialPorts.credentials().setPassword(id, PASSWORD_HASH, Instant.now(), false);
            }
        });
    }

    protected ApiClient browser() {
        return new ApiClient(port);
    }

    protected ApiClient signedIn(String username) {
        ApiClient client = browser();
        client.login(username, PASSWORD).expect(200);
        return client;
    }

    protected ApiClient admin() {
        return signedIn("admin");
    }

    /** Dr Rana Haddad: attending doctor on MED. */
    protected ApiClient drHaddad() {
        return signedIn("r.haddad");
    }

    /** Dr Omar Nasser: a doctor with no ward assignment. */
    protected ApiClient drNasser() {
        return signedIn("o.nasser");
    }

    /** Layla Saleh: nurse on MED. */
    protected ApiClient nurseMed() {
        return signedIn("l.saleh");
    }

    /** Karim Odeh: nurse on SURG. */
    protected ApiClient nurseSurg() {
        return signedIn("k.odeh");
    }
}
