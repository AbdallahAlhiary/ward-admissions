package io.github.abdallahalhiary.wardadmissions.platform.bootstrap;

import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * A new (non-demo) deployment has no accounts, and only an administrator can create one. Setting
 * {@code BOOTSTRAP_ADMIN_USERNAME} and {@code BOOTSTRAP_ADMIN_PASSWORD} for the first start creates that
 * administrator with a temporary password, to be replaced at the first sign-in; afterwards the settings do nothing and
 * should be removed. The password is never logged.
 */
@Component
@ConditionalOnExpression(
        "'${ward-admissions.bootstrap.admin-username:}' != '' and !${ward-admissions.demo.enabled:false}")
class FirstAdministrator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FirstAdministrator.class);

    private final StaffAdministrationService staff;
    private final String username;
    private final String password;

    FirstAdministrator(
            StaffAdministrationService staff,
            @Value("${ward-admissions.bootstrap.admin-username}") String username,
            @Value("${ward-admissions.bootstrap.admin-password:}") String password) {
        this.staff = staff;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (password.isBlank()) {
            throw new IllegalStateException("BOOTSTRAP_ADMIN_USERNAME is set but BOOTSTRAP_ADMIN_PASSWORD is not");
        }
        staff.bootstrapAdministrator(username, password)
                .ifPresentOrElse(
                        id -> log.info(
                                "Created the first administrator, {}; the password must be changed at sign-in",
                                username),
                        () -> log.info("An administrator already exists; BOOTSTRAP_ADMIN_* can be removed"));
    }
}
