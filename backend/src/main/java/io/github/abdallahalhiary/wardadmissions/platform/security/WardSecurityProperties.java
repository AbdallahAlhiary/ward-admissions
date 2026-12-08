package io.github.abdallahalhiary.wardadmissions.platform.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param cookieSecure whether the session and CSRF cookies carry {@code Secure}. True everywhere except a plain-HTTP
 *     local run.
 * @param sessionAbsoluteLifetime how long a session may last however active it is; the idle timeout is
 *     {@code spring.session.timeout}
 * @param proxy the shared-secret check that only lets requests through the Pages Function reach the API
 */
@ConfigurationProperties("ward-admissions.security")
public record WardSecurityProperties(boolean cookieSecure, Duration sessionAbsoluteLifetime, Proxy proxy) {

    public WardSecurityProperties {
        if (sessionAbsoluteLifetime == null) {
            sessionAbsoluteLifetime = Duration.ofHours(12);
        }
        if (proxy == null) {
            proxy = new Proxy(true, null);
        }
    }

    /**
     * @param required refuse API requests that do not carry the secret. Only a local development run turns this off.
     * @param sharedSecret the value the proxy sends in {@code X-Ward-Proxy-Auth}; at least 32 characters
     */
    public record Proxy(boolean required, String sharedSecret) {

        static final int MIN_SECRET_LENGTH = 32;

        @Override
        public String toString() {
            return "Proxy[required=" + required + "]"; // never print the secret
        }
    }
}
