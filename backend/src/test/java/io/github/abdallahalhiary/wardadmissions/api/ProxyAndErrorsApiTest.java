package io.github.abdallahalhiary.wardadmissions.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.support.ApiClient;
import io.github.abdallahalhiary.wardadmissions.support.ApiTest;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Origin protection (only the Pages proxy may call the API) and the error format: every failure is a problem
 * document with a stable code and a request id, and none carries a stack trace, SQL or an internal class name.
 */
class ProxyAndErrorsApiTest extends ApiTest {

    @Test
    void withoutTheProxySecretTheApiLooksLikeItDoesNotExist() {
        ApiClient direct = browser().withoutProxySecret();
        for (String path : new String[] {"/api/v1/auth/csrf", "/api/v1/auth/me", "/api/v1/wards", "/", "/error"}) {
            ApiClient.Response r = direct.get(path);
            assertThat(r.status()).as(path).isEqualTo(404);
            assertThat(r.setCookies()).as("no cookies for strangers").isEmpty();
        }
        assertThat(direct.post("/api/v1/auth/login", Map.of("username", "admin", "password", PASSWORD))
                        .status())
                .isEqualTo(404);
        assertThat(browser()
                        .withProxySecret("not-the-secret-but-long-enough-0123456789")
                        .get("/api/v1/auth/csrf")
                        .status())
                .isEqualTo(404);
        direct.get("/actuator/health").expect(200);
        assertThat(direct.get("/api/v1/health").status()).isEqualTo(404);
    }

    @Test
    void theAppCanAskWhetherTheApiIsReadyThroughTheProxyWithoutSigningIn() {
        ApiClient.Response ready = browser().get("/api/v1/health").expect(200);
        assertThat(ready.json().path("status").asString()).isEqualTo("UP");
        assertThat(ready.header("Cache-Control")).contains("no-store");
        assertThat(ready.setCookies())
                .as("asking does not start a session")
                .noneMatch(c -> c.startsWith("__Host-WARDSESSION"));
    }

    @Test
    void aStolenSessionCookieIsUselessWithoutTheProxy() {
        ApiClient nurse = nurseMed();
        ApiClient direct = browser().withoutProxySecret();
        direct.cookies().putAll(nurse.cookies());
        assertThat(direct.get("/api/v1/auth/me").status()).isEqualTo(404);
    }

    @Test
    void theRequestIdIsKeptWhenWellFormedAndReplacedOtherwise() {
        ApiClient nurse = nurseMed();
        assertThat(nurse.get("/api/v1/wards", "X-Request-Id", "abc-123-def-456").header("X-Request-Id"))
                .isEqualTo("abc-123-def-456");
        String replaced = nurse.get("/api/v1/wards", "X-Request-Id", "<script>").header("X-Request-Id");
        assertThat(replaced).matches("[0-9a-f-]{36}");
        ApiClient.Response problem = nurse.get("/api/v1/admissions/" + java.util.UUID.randomUUID());
        assertThat(problem.json().path("requestId").asString()).isEqualTo(problem.header("X-Request-Id"));
    }

    @Test
    void malformedRequestsGetAProblemWithoutInternals() {
        ApiClient nurse = nurseMed();
        ApiClient.Response badJson = nurse.send(
                "POST",
                "/api/v1/patients",
                "{\"givenName\": ",
                "Idempotency-Key",
                java.util.UUID.randomUUID().toString());
        assertThat(badJson.status()).isEqualTo(400);
        assertThat(badJson.code()).isEqualTo("VALIDATION_FAILED");

        ApiClient.Response badId = nurse.get("/api/v1/patients/not-a-uuid");
        assertThat(badId.status()).isEqualTo(400);

        ApiClient.Response badEnum = nurse.postOnce(
                "/api/v1/patients",
                Map.of("givenName", "A", "familyName", "B", "dateOfBirth", "1990-01-01", "sex", "ROBOT"));
        assertThat(badEnum.status()).isEqualTo(400);

        ApiClient.Response noKey = nurse.post(
                "/api/v1/patients",
                Map.of("givenName", "A", "familyName", "B", "dateOfBirth", "1990-01-01", "sex", "FEMALE"));
        assertThat(noKey.status()).isEqualTo(400);
        assertThat(noKey.json().path("errors").get(0).path("field").asString()).isEqualTo("Idempotency-Key");

        ApiClient.Response unknownPath = nurse.get("/api/v1/nothing-here");
        assertThat(unknownPath.status()).isEqualTo(404);
        assertThat(unknownPath.code()).isEqualTo("NOT_FOUND");

        ApiClient.Response wrongMethod = nurse.send("PATCH", "/api/v1/wards", "{}");
        assertThat(wrongMethod.status()).isEqualTo(405);

        for (ApiClient.Response r :
                new ApiClient.Response[] {badJson, badId, badEnum, noKey, unknownPath, wrongMethod}) {
            assertThat(r.header("Content-Type")).startsWith("application/problem+json");
            assertThat(r.body()).doesNotContain("Exception", "at io.", "at org.", "java.", "jackson", "SQL", "select ");
        }
    }

    @Test
    void oversizedBodiesAreRefusedBeforeTheyAreRead() {
        ApiClient nurse = nurseMed();
        String huge = "{\"givenName\":\"" + "x".repeat(70_000) + "\"}";
        ApiClient.Response r = nurse.send(
                "POST",
                "/api/v1/patients",
                huge,
                "Idempotency-Key",
                java.util.UUID.randomUUID().toString());
        assertThat(r.status()).isEqualTo(413);
        assertThat(r.code()).isEqualTo("CONTENT_TOO_LARGE");
    }

    @Test
    void responsesAreNeverCacheable() {
        ApiClient nurse = nurseMed();
        assertThat(nurse.get("/api/v1/auth/me").header("Cache-Control")).contains("no-store");
        assertThat(nurse.get("/api/v1/wards").header("Cache-Control")).contains("no-store");
    }
}
