package io.github.abdallahalhiary.wardadmissions.platform.security;

import io.github.abdallahalhiary.wardadmissions.auth.application.AuthenticationService;
import io.github.abdallahalhiary.wardadmissions.auth.application.PasswordHasher;
import io.github.abdallahalhiary.wardadmissions.platform.web.Problems;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

/**
 * All web security in one place.
 *
 * <ul>
 *   <li>Everything except health, the CSRF token and sign-in needs a session. Roles and record access are not decided
 *       here: every use case checks them against the database (ADR 8), so no URL can be reached around them.
 *   <li>Sessions live in PostgreSQL (Spring Session JDBC). Cookie: {@code __Host-WARDSESSION}, Secure, HttpOnly,
 *       SameSite=Lax, Path=/. Idle timeout 30 minutes, absolute lifetime 12 hours.
 *   <li>CSRF: the SPA pattern. {@code __Host-XSRF-TOKEN} cookie (Secure, SameSite=Strict, readable by the page;
 *       {@code XSRF-TOKEN} on a plain-HTTP local run) echoed in {@code X-XSRF-TOKEN} on every request that changes
 *       something, sign-in included.
 *   <li>Errors are problem details: 401 {@code AUTHENTICATION_REQUIRED}, 403 {@code CSRF_TOKEN_INVALID} or
 *       {@code ACCESS_DENIED}.
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WardSecurityProperties.class)
class SecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    @Bean
    SecurityFilterChain apiSecurity(
            HttpSecurity http,
            CookieCsrfTokenRepository csrfTokens,
            SecurityContextRepository contexts,
            WardSecurityProperties properties,
            AuthenticationService authentication,
            Problems problems)
            throws Exception {
        http.authorizeHttpRequests(auth -> auth.requestMatchers("/actuator/health", "/actuator/health/**")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/health")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf", "/api/v1/auth/session")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/demo") // only exists in a demo deployment
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .securityContext(context -> context.securityContextRepository(contexts))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(fixation -> fixation.changeSessionId()))
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout")
                        .addLogoutHandler((request, response, auth) -> {
                            if (auth != null && auth.getPrincipal() instanceof StaffPrincipal principal) {
                                try {
                                    authentication.recordLogout(principal.id());
                                } catch (RuntimeException e) {
                                    log.warn("sign-out not audited: {}", e.toString());
                                }
                            }
                        })
                        .logoutSuccessHandler(
                                (request, response, auth) -> response.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .exceptionHandling(ex -> ex.authenticationEntryPoint((request, response, e) -> problems.write(
                                request,
                                response,
                                HttpStatus.UNAUTHORIZED,
                                "AUTHENTICATION_REQUIRED",
                                "Sign in to continue.",
                                null))
                        .accessDeniedHandler((request, response, e) -> {
                            boolean csrf = e instanceof CsrfException;
                            problems.write(
                                    request,
                                    response,
                                    HttpStatus.FORBIDDEN,
                                    csrf ? "CSRF_TOKEN_INVALID" : "ACCESS_DENIED",
                                    csrf
                                            ? "The request's CSRF token is missing or out of date. Reload and retry."
                                            : "You are not permitted to do this.",
                                    null);
                        }))
                .addFilterBefore(
                        new SessionPolicyFilter(properties.sessionAbsoluteLifetime(), authentication, problems),
                        AuthorizationFilter.class)
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .headers(headers -> headers.contentSecurityPolicy(
                                csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)));
        return http.build();
    }

    @Bean
    CookieCsrfTokenRepository csrfTokenRepository(WardSecurityProperties properties) {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        // With __Host- no other host (a sibling subdomain under a future custom domain) can plant a token cookie.
        repository.setCookieName(properties.cookieSecure() ? "__Host-XSRF-TOKEN" : "XSRF-TOKEN");
        repository.setCookiePath("/");
        repository.setCookieCustomizer(
                cookie -> cookie.secure(properties.cookieSecure()).sameSite("Strict"));
        return repository;
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(
                new RequestAttributeSecurityContextRepository(), new HttpSessionSecurityContextRepository());
    }

    @Bean
    SessionLogin sessionLogin(CookieCsrfTokenRepository csrfTokens, SecurityContextRepository contexts) {
        return new SessionLogin(
                new CompositeSessionAuthenticationStrategy(List.of(
                        new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokens))),
                contexts);
    }

    @Bean
    FilterRegistrationBean<ProxyGateFilter> proxyGateFilter(WardSecurityProperties properties, Problems problems) {
        FilterRegistrationBean<ProxyGateFilter> registration =
                new FilterRegistrationBean<>(new ProxyGateFilter(properties.proxy(), problems));
        registration.setOrder(ProxyGateFilter.ORDER);
        return registration;
    }

    /**
     * A {@code __Host-} cookie is dropped by browsers unless it is Secure, which would make sign-in silently fail. Stop
     * at startup instead.
     */
    @Bean
    Object sessionCookieCheck(
            @Value("${server.servlet.session.cookie.name:SESSION}") String name,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secure,
            WardSecurityProperties properties) {
        if ((name.startsWith("__Host-") || name.startsWith("__Secure-")) && !(secure && properties.cookieSecure())) {
            throw new IllegalStateException("session cookie " + name + " needs COOKIE_SECURE=true");
        }
        return name;
    }

    /** Delegating encoder: new hashes use the current default (bcrypt) and old ones stay verifiable. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    PasswordHasher passwordHasher(PasswordEncoder encoder) {
        return new BcryptPasswordHasher(encoder);
    }
}
