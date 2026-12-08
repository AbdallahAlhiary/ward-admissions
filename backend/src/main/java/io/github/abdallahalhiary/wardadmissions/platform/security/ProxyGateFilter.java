package io.github.abdallahalhiary.wardadmissions.platform.security;

import io.github.abdallahalhiary.wardadmissions.platform.web.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Only the Pages Function may call the API. It sends a shared secret in {@value #SECRET_HEADER}; anything without
 * it, such as a request straight to the Render hostname, gets the same 404 as a path that does not exist, before any
 * session is loaded or any database query runs. Health checks stay open so the host can probe the service.
 *
 * <p>The client address used for sign-in throttling comes from {@value #CLIENT_ADDRESS_HEADER}, which the proxy sets
 * from Cloudflare's {@code CF-Connecting-IP}, and only when the secret is valid. {@code X-Forwarded-For} is never read:
 * the client can write anything into it.
 */
public final class ProxyGateFilter extends OncePerRequestFilter {

    public static final String SECRET_HEADER = "X-Ward-Proxy-Auth";
    public static final String CLIENT_ADDRESS_HEADER = "X-Ward-Client-IP";
    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10; // before Spring Session (MIN + 50) and Security

    /** No request of this API needs more; the proxy has the same limit. */
    static final long MAX_BODY_BYTES = 64 * 1024;

    private static final String CLIENT_ADDRESS_ATTRIBUTE = ProxyGateFilter.class.getName() + ".clientAddress";
    private static final Pattern IP_LITERAL = Pattern.compile("[0-9A-Fa-f:.]{2,45}");
    private static final Logger log = LoggerFactory.getLogger(ProxyGateFilter.class);

    private final boolean required;
    private final byte[] secretDigest;
    private final Problems problems;

    ProxyGateFilter(WardSecurityProperties.Proxy settings, Problems problems) {
        this.required = settings.required();
        this.problems = problems;
        String secret = settings.sharedSecret();
        if (secret != null && !secret.isBlank() && secret.length() < WardSecurityProperties.Proxy.MIN_SECRET_LENGTH) {
            throw new IllegalStateException("ward-admissions.security.proxy.shared-secret must be at least "
                    + WardSecurityProperties.Proxy.MIN_SECRET_LENGTH + " characters");
        }
        if (required && (secret == null || secret.isBlank())) {
            throw new IllegalStateException("PROXY_SHARED_SECRET is not set. The API only accepts requests through the "
                    + "Pages proxy; set the same secret in both places (or, for a local run only, use the local "
                    + "profile).");
        }
        this.secretDigest = secret == null || secret.isBlank() ? null : digest(secret);
        if (!required) {
            log.warn("proxy check is OFF: the API accepts requests from any client (local development only)");
        }
    }

    public static String clientAddress(HttpServletRequest request) {
        Object address = request.getAttribute(CLIENT_ADDRESS_ATTRIBUTE);
        return address == null ? request.getRemoteAddr() : address.toString();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/actuator/health") || path.startsWith("/actuator/health/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean verified = secretDigest != null && matches(request.getHeader(SECRET_HEADER));
        if (required && !verified) {
            problems.write(request, response, HttpStatus.NOT_FOUND, "NOT_FOUND", "No such resource.", null);
            return;
        }
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            problems.write(
                    request,
                    response,
                    HttpStatus.CONTENT_TOO_LARGE,
                    "CONTENT_TOO_LARGE",
                    "The request body is too large.",
                    null);
            return;
        }
        String forwarded = request.getHeader(CLIENT_ADDRESS_HEADER);
        String address =
                verified && forwarded != null && IP_LITERAL.matcher(forwarded).matches()
                        ? forwarded
                        : request.getRemoteAddr();
        request.setAttribute(CLIENT_ADDRESS_ATTRIBUTE, address);
        chain.doFilter(request, response);
    }

    /** Compares digests, so the comparison takes the same time whatever the input's length or content. */
    private boolean matches(String given) {
        return given != null && MessageDigest.isEqual(secretDigest, digest(given));
    }

    private static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
