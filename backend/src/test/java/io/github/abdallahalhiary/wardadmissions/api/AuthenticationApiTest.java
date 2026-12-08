package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Sign-in, sessions, sign-out, CSRF and what the cookies look like, over real HTTP with production settings. */
@ExtendWith(OutputCaptureExtension.class)
class AuthenticationApiTest extends ApiTest {

    @Test
    void signingInSetsAHostOnlySecureHttpOnlySessionCookieAndReturnsTheStoredIdentity() {
        ApiClient browser = browser();
        browser.get("/api/v1/auth/csrf").expect(204);
        ApiClient.Response login = browser.post(
                        "/api/v1/auth/login", Map.of("username", "L.Saleh ", "password", PASSWORD, "role", "ADMIN"))
                .expect(200);

        String cookie = login.setCookie("__Host-WARDSESSION");
        assertThat(cookie)
                .contains("Secure", "HttpOnly", "SameSite=Lax", "Path=/")
                .doesNotContain("Domain=");
        String csrf = login.setCookie("__Host-XSRF-TOKEN");
        assertThat(csrf).contains("Secure", "SameSite=Strict", "Path=/").doesNotContain("HttpOnly");

        // The role comes from the database; the "role" the client sent is ignored.
        assertThat(login.json().path("role").asString()).isEqualTo("NURSE");
        assertThat(login.json().path("username").asString()).isEqualTo("l.saleh");
        assertThat(login.json().path("wards").get(0).path("code").asString()).isEqualTo("MED");
        assertThat(browser.get("/api/v1/auth/me").expect(200).json().path("id").asString())
                .isEqualTo(h.nurseMed.toString());
        assertThat(lastAudit(AuditAction.LOGIN_SUCCEEDED).actorId()).isEqualTo(h.nurseMed);
    }

    @Test
    void theAppCanAskWhetherItIsSignedInWithoutGettingAnError() {
        ApiClient browser = browser();
        ApiClient.Response before = browser.get("/api/v1/auth/session").expect(200);
        assertThat(before.json().path("signedIn").asBoolean()).isFalse();
        assertThat(before.json().path("user").isNull()).isTrue();

        browser.post("/api/v1/auth/login", Map.of("username", "l.saleh", "password", PASSWORD))
                .expect(200);
        ApiClient.Response after = browser.get("/api/v1/auth/session").expect(200);
        assertThat(after.json().path("signedIn").asBoolean()).isTrue();
        assertThat(after.json().path("user").path("id").asString()).isEqualTo(h.nurseMed.toString());

        browser.post("/api/v1/auth/logout", null).expect(204);
        assertThat(browser.get("/api/v1/auth/session")
                        .expect(200)
                        .json()
                        .path("signedIn")
                        .asBoolean())
                .isFalse();
    }

    @Test
    void theSessionIdAndTheCsrfTokenChangeAtSignInSoEarlierValuesAreWorthless() {
        ApiClient browser = browser();
        browser.get("/api/v1/auth/csrf").expect(204);
        String csrfBefore = browser.csrfToken();
        browser.post("/api/v1/auth/login", Map.of("username", "l.saleh", "password", PASSWORD))
                .expect(200);
        String firstSession = browser.cookie("__Host-WARDSESSION");
        assertThat(browser.csrfToken()).isNotEqualTo(csrfBefore);

        // A second sign-in in the same browser (for example by someone else at a shared computer) gets a new id.
        browser.post("/api/v1/auth/login", Map.of("username", "r.haddad", "password", PASSWORD))
                .expect(200);
        String secondSession = browser.cookie("__Host-WARDSESSION");
        assertThat(secondSession).isNotEqualTo(firstSession);
        ApiClient replay = browser().setCookie("__Host-WARDSESSION", firstSession);
        assertThat(replay.get("/api/v1/auth/me").status()).isEqualTo(401);

        // A token seen before sign-in (for example by a script on the login page) does not match the new cookie.
        ApiClient staleToken = browser().withoutCsrf();
        staleToken.cookies().putAll(browser.cookies());
        ApiClient.Response refused = staleToken.post("/api/v1/auth/logout", null, "X-XSRF-TOKEN", csrfBefore);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.code()).isEqualTo("CSRF_TOKEN_INVALID");
    }

    @Test
    void everyFailureLooksTheSameToTheClientAndTheAuditSaysWhy() {
        h.staffAdmin.create(
                h.admin, "no.password", "Never Set", io.github.abdallahalhiary.wardadmissions.staff.domain.Role.NURSE);
        ApiClient.Response wrongPassword =
                browser().login("l.saleh", "not the password").expect(401);
        ApiClient.Response unknownUser =
                browser().login("nobody.here", PASSWORD).expect(401);
        ApiClient.Response noPassword = browser().login("no.password", PASSWORD).expect(401);
        h.staffAdmin.deactivate(h.admin, h.nurseSurg, h.staff(h.nurseSurg).version());
        ApiClient.Response inactive = browser().login("k.odeh", PASSWORD).expect(401);

        for (ApiClient.Response r : List.of(wrongPassword, unknownUser, noPassword, inactive)) {
            assertThat(r.code()).isEqualTo("AUTHENTICATION_FAILED");
            assertThat(r.json().path("detail").asString()).isEqualTo("the username or password is incorrect");
            assertThat(r.header("Content-Type")).startsWith("application/problem+json");
        }
        assertThat(h.database.auditTrail().stream()
                        .filter(e -> e.action() == AuditAction.LOGIN_FAILED)
                        .map(e -> e.details().get("reason")))
                .containsExactly("WRONG_PASSWORD", "UNKNOWN_USERNAME", "NO_PASSWORD_SET", "ACCOUNT_INACTIVE");
        assertThat(h.database.auditTrail().stream()
                        .filter(e -> e.action() == AuditAction.LOGIN_FAILED)
                        .map(AuditEvent::actorId))
                .containsOnly(StaffId.ANONYMOUS);
    }

    @Test
    void signInNeedsTheCsrfTokenToo() {
        ApiClient browser = browser().withoutCsrf();
        browser.get("/api/v1/auth/csrf").expect(204);
        ApiClient.Response refused =
                browser.post("/api/v1/auth/login", Map.of("username", "l.saleh", "password", PASSWORD));
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.code()).isEqualTo("CSRF_TOKEN_INVALID");
    }

    @Test
    void withoutASessionEverythingButHealthCsrfAndSignInIsRefused() {
        ApiClient anonymous = browser();
        for (String path : List.of("/api/v1/auth/me", "/api/v1/patients?q=ab", "/api/v1/wards", "/api/v1/audit")) {
            ApiClient.Response r = anonymous.get(path);
            assertThat(r.status()).as(path).isEqualTo(401);
            assertThat(r.code()).isEqualTo("AUTHENTICATION_REQUIRED");
            assertThat(r.json().path("requestId").asString()).isNotBlank();
        }
    }

    @Test
    void signingOutEndsTheSessionOnTheServer() {
        ApiClient nurse = nurseMed();
        String session = nurse.cookie("__Host-WARDSESSION");
        ApiClient.Response out = nurse.post("/api/v1/auth/logout", null).expect(204);
        assertThat(out.setCookie("__Host-WARDSESSION")).contains("Max-Age=0");

        ApiClient replay = browser().setCookie("__Host-WARDSESSION", session);
        assertThat(replay.get("/api/v1/auth/me").status()).isEqualTo(401);
        assertThat(lastAudit(AuditAction.LOGOUT).actorId()).isEqualTo(h.nurseMed);
        assertThat(h.database
                        .ownerJdbc()
                        .sql("select count(*) from spring_session")
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void sessionsSurviveAsRowsInPostgresIndexedByStaffId() {
        nurseMed();
        drHaddad();
        assertThat(h.database
                        .ownerJdbc()
                        .sql("select principal_name from spring_session order by principal_name")
                        .query(String.class)
                        .list())
                .containsExactlyInAnyOrder(h.nurseMed.toString(), h.drHaddad.toString());
    }

    @Test
    void deactivatingAnAccountEndsItsSessionsAtOnce() {
        ApiClient nurse = nurseSurg();
        nurse.get("/api/v1/auth/me").expect(200);
        ApiClient admin = admin();
        long version = admin.get("/api/v1/staff")
                .expect(200)
                .json()
                .valueStream()
                .filter(s -> s.path("username").asString().equals("k.odeh"))
                .findFirst()
                .orElseThrow()
                .path("version")
                .asLong();
        admin.post("/api/v1/staff/" + h.nurseSurg + "/deactivate", Map.of("expectedVersion", version))
                .expect(204);

        assertThat(nurse.get("/api/v1/auth/me").status()).isEqualTo(401);
        assertThat(browser().login("k.odeh", PASSWORD).status()).isEqualTo(401);
    }

    @Test
    void aTemporaryPasswordMustBeReplacedBeforeAnythingElse() {
        ApiClient doctor = drNasser();
        ApiClient admin = admin();
        admin.post("/api/v1/staff/" + h.drNasser + "/password-reset", Map.of("temporaryPassword", "Temporary-Pass-42"))
                .expect(204);
        assertThat(doctor.get("/api/v1/auth/me").status())
                .as("old session ended")
                .isEqualTo(401);
        assertThat(lastAudit(AuditAction.PASSWORD_RESET).details()).containsEntry("sessionsEnded", "1");

        ApiClient again = browser();
        assertThat(again.login("o.nasser", PASSWORD).status()).isEqualTo(401);
        ApiClient.Response login = again.login("o.nasser", "Temporary-Pass-42").expect(200);
        assertThat(login.json().path("mustChangePassword").asBoolean()).isTrue();
        ApiClient.Response blocked = again.get("/api/v1/wards");
        assertThat(blocked.status()).isEqualTo(403);
        assertThat(blocked.code()).isEqualTo("PASSWORD_CHANGE_REQUIRED");

        String sessionBefore = again.cookie("__Host-WARDSESSION");
        again.post(
                        "/api/v1/auth/password",
                        Map.of("currentPassword", "Temporary-Pass-42", "newPassword", "a much better passphrase"))
                .expect(204);
        assertThat(again.cookie("__Host-WARDSESSION")).isNotEqualTo(sessionBefore);
        again.get("/api/v1/wards").expect(200);
        assertThat(again.get("/api/v1/auth/me")
                        .json()
                        .path("mustChangePassword")
                        .asBoolean())
                .isFalse();
        browser().login("o.nasser", "a much better passphrase").expect(200);
    }

    @Test
    void changingAPasswordChecksTheCurrentOneAppliesThePolicyAndEndsOtherSessions() {
        ApiClient laptop = nurseMed();
        ApiClient phone = nurseMed();

        ApiClient.Response wrong = laptop.post(
                "/api/v1/auth/password", Map.of("currentPassword", "guess", "newPassword", "a much better passphrase"));
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(wrong.json().path("errors").get(0).path("field").asString()).isEqualTo("currentPassword");

        ApiClient.Response weak =
                laptop.post("/api/v1/auth/password", Map.of("currentPassword", PASSWORD, "newPassword", "short"));
        assertThat(weak.status()).isEqualTo(400);
        assertThat(weak.body()).doesNotContain("short\"").contains("12 to 64 characters");

        ApiClient.Response containsUsername = laptop.post(
                "/api/v1/auth/password", Map.of("currentPassword", PASSWORD, "newPassword", "my name is l.saleh ok"));
        assertThat(containsUsername.body()).contains("must not contain the username");

        laptop.post(
                        "/api/v1/auth/password",
                        Map.of("currentPassword", PASSWORD, "newPassword", "a much better passphrase"))
                .expect(204);
        laptop.get("/api/v1/auth/me").expect(200);
        assertThat(phone.get("/api/v1/auth/me").status()).isEqualTo(401);
        assertThat(lastAudit(AuditAction.PASSWORD_CHANGED).details()).containsEntry("otherSessionsEnded", "1");
    }

    @Test
    void passwordsSessionIdsAndTheProxySecretNeverReachTheLog(CapturedOutput output) {
        ApiClient nurse = nurseMed();
        browser().login("l.saleh", "a wrong password typed here").expect(401);
        browser().login("someone typed their password as username", "x").expect(401);
        nurse.post(
                        "/api/v1/auth/password",
                        Map.of("currentPassword", PASSWORD, "newPassword", "another long passphrase"))
                .expect(204);

        assertThat(output.getAll())
                .doesNotContain(PASSWORD)
                .doesNotContain("a wrong password typed here")
                .doesNotContain("another long passphrase")
                .doesNotContain("someone typed their password")
                .doesNotContain(nurse.cookie("__Host-WARDSESSION"))
                .doesNotContain(io.github.abdallahalhiary.wardadmissions.support.TestDatabase.PROXY_SECRET);
        assertThat(output.getAll()).contains("POST /api/v1/auth/login 401");
    }

    private AuditEvent lastAudit(AuditAction action) {
        return h.database.auditTrail().stream()
                .filter(e -> e.action() == action)
                .reduce((a, b) -> b)
                .orElseThrow(() -> new AssertionError("no " + action + " event"));
    }
}
