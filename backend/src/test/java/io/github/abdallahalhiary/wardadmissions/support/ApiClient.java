package io.github.abdallahalhiary.wardadmissions.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A browser-like HTTP client for the API, talking to the real server over a socket. It keeps cookies the way a
 * browser does for one host (Secure cookies included: the "proxy" in front of a real deployment is HTTPS), echoes the
 * {@code XSRF-TOKEN} cookie as {@code X-XSRF-TOKEN}, and plays the Pages Function by adding the proxy secret and the
 * client address. Each instance is one browser.
 */
public final class ApiClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final String base;
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private String proxySecret = TestDatabase.PROXY_SECRET;
    private String clientAddress = "203.0.113.10";
    private boolean sendCsrf = true;

    public ApiClient(int port) {
        this.base = "http://localhost:" + port;
    }

    public ApiClient withoutProxySecret() {
        this.proxySecret = null;
        return this;
    }

    public ApiClient withProxySecret(String secret) {
        this.proxySecret = secret;
        return this;
    }

    public ApiClient from(String address) {
        this.clientAddress = address;
        return this;
    }

    public ApiClient withoutCsrf() {
        this.sendCsrf = false;
        return this;
    }

    public Map<String, String> cookies() {
        return cookies;
    }

    /** The CSRF cookie's value, as the app's JavaScript reads it. */
    public String csrfToken() {
        return cookies.getOrDefault("__Host-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
    }

    public String cookie(String name) {
        return cookies.get(name);
    }

    public ApiClient setCookie(String name, String value) {
        cookies.put(name, value);
        return this;
    }

    /** Fetches a CSRF token and signs in. */
    public Response login(String username, String password) {
        get("/api/v1/auth/csrf").expect(204);
        return post("/api/v1/auth/login", Map.of("username", username, "password", password));
    }

    public Response get(String path, String... headers) {
        return send("GET", path, null, headers);
    }

    public Response post(String path, Object body, String... headers) {
        return send("POST", path, body, headers);
    }

    /** POST with a fresh Idempotency-Key, as the app sends for every create or state change. */
    public Response postOnce(String path, Object body) {
        return send("POST", path, body, "Idempotency-Key", UUID.randomUUID().toString());
    }

    public Response put(String path, Object body, String... headers) {
        return send("PUT", path, body, headers);
    }

    public Response delete(String path, String... headers) {
        return send("DELETE", path, null, headers);
    }

    public Response send(String method, String path, Object body, String... headers) {
        HttpRequest.Builder request =
                HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(30));
        String payload;
        if (body == null) {
            payload = null;
        } else if (body instanceof String raw) {
            payload = raw;
        } else {
            payload = JSON.writeValueAsString(body);
        }
        request.method(
                method,
                payload == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(payload));
        if (payload != null) {
            request.header("Content-Type", "application/json");
        }
        request.header("Accept", "application/json, application/problem+json, */*");
        if (proxySecret != null) {
            request.header("X-Ward-Proxy-Auth", proxySecret);
            request.header("X-Ward-Client-IP", clientAddress);
        }
        if (!cookies.isEmpty()) {
            request.header(
                    "Cookie",
                    String.join(
                            "; ",
                            cookies.entrySet().stream()
                                    .map(e -> e.getKey() + "=" + e.getValue())
                                    .toList()));
        }
        if (sendCsrf && csrfToken() != null) {
            request.header("X-XSRF-TOKEN", csrfToken());
        }
        for (int i = 0; i + 1 < headers.length; i += 2) {
            request.header(headers[i], headers[i + 1]);
        }
        try {
            HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            List<String> setCookies = response.headers().allValues("Set-Cookie");
            setCookies.forEach(this::store);
            return new Response(response.statusCode(), response.headers().map(), response.body(), setCookies);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void store(String setCookie) {
        String[] parts = setCookie.split(";");
        String[] pair = parts[0].split("=", 2);
        String name = pair[0].strip();
        String value = pair.length > 1 ? pair[1].strip() : "";
        boolean expired = value.isEmpty();
        for (String attribute : parts) {
            String a = attribute.strip().toLowerCase(java.util.Locale.ROOT);
            if (a.equals("max-age=0") || a.startsWith("expires=thu, 01 jan 1970")) {
                expired = true;
            }
        }
        if (expired) {
            cookies.remove(name);
        } else {
            cookies.put(name, value);
        }
    }

    public record Response(int status, Map<String, List<String>> headers, String body, List<String> setCookies) {

        public Response expect(int expected) {
            if (status != expected) {
                throw new AssertionError("expected HTTP " + expected + " but got " + status + ": " + body);
            }
            return this;
        }

        public JsonNode json() {
            return JSON.readTree(body);
        }

        public String code() {
            return json().path("code").asString();
        }

        public String header(String name) {
            return headers.entrySet().stream()
                    .filter(e -> e.getKey().equalsIgnoreCase(name))
                    .flatMap(e -> e.getValue().stream())
                    .findFirst()
                    .orElse(null);
        }

        public String setCookie(String name) {
            return setCookies.stream()
                    .filter(c -> c.startsWith(name + "="))
                    .reduce((a, b) -> b)
                    .orElse(null);
        }

        public UUID id() {
            return UUID.fromString(json().path("id").asString());
        }
    }
}
