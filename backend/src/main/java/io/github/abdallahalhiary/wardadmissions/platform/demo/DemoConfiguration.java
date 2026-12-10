package io.github.abdallahalhiary.wardadmissions.platform.demo;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionService;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialPorts;
import io.github.abdallahalhiary.wardadmissions.auth.domain.PasswordPolicy;
import io.github.abdallahalhiary.wardadmissions.demo.application.DemoSeeder;
import io.github.abdallahalhiary.wardadmissions.demo.application.DemoService;
import io.github.abdallahalhiary.wardadmissions.demo.application.DemoServices;
import io.github.abdallahalhiary.wardadmissions.demo.application.SeedClock;
import io.github.abdallahalhiary.wardadmissions.demo.infrastructure.JdbcDemoData;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientService;
import io.github.abdallahalhiary.wardadmissions.platform.web.Problems;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalog;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalogService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureService;
import io.github.abdallahalhiary.wardadmissions.shared.application.TransactionRunner;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.infrastructure.JdbcDirectory;
import io.github.abdallahalhiary.wardadmissions.shared.infrastructure.JdbcIdempotencyStore;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardAdministrationService;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * The public demo: fictional data seeded through the ordinary use cases, three system-managed accounts with a public
 * password, a reset on a schedule and on request, and a write limit per client address. Active only with the
 * {@code demo} profile (application-demo.yml), which also adds the Flyway location holding {@code demo_reset()}.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "ward-admissions.demo.enabled", havingValue = "true")
@EnableConfigurationProperties(DemoProperties.class)
@EnableScheduling
public class DemoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(DemoConfiguration.class);

    @Bean
    DemoService demoService(
            DemoProperties properties,
            Clock clock,
            TransactionRunner transactions,
            UseCaseSupport support,
            StaffRepository staff,
            AuditLog audit,
            JdbcIdempotencyStore idempotency,
            JdbcClient jdbc,
            PatientRepository patients,
            AdmissionRepository admissions,
            WardRepository wards,
            ProcedureCatalog catalog,
            ProcedureOrderRepository orders,
            CredentialPorts credentials) {
        if (properties.password() == null || properties.password().isBlank()) {
            throw new IllegalStateException("the demo profile needs DEMO_PASSWORD");
        }
        PasswordPolicy.check("DEMO_PASSWORD", properties.password(), DemoSeeder.DOCTOR);

        // The seeder's own copies of the use cases, identical except for the clock, so the history it writes is dated
        // in the past. They share the transaction runner, so a reset is one transaction.
        SeedClock seedClock = new SeedClock(clock.getZone());
        UseCaseSupport seeding =
                new UseCaseSupport(seedClock, transactions, staff, audit, idempotency, new JdbcDirectory(jdbc));
        DemoServices services = new DemoServices(
                seedClock,
                new PatientService(seeding, patients, admissions, orders),
                new AdmissionService(seeding, admissions, patients, wards, staff, orders),
                new WardAdministrationService(seeding, wards, admissions, patients),
                new StaffAdministrationService(seeding, staff, wards, admissions, credentials),
                new ProcedureCatalogService(seeding, catalog),
                new ProcedureService(seeding, orders, catalog, admissions, patients, wards),
                staff,
                admissions,
                orders,
                credentials.credentials(),
                credentials.hasher());
        return new DemoService(
                support,
                new JdbcDemoData(jdbc),
                new DemoSeeder(services),
                properties.password(),
                properties.minimumResetInterval(),
                properties.maximumAge());
    }

    /** Fails startup if the database lacks the demo function (the profile is half applied), then seeds or refreshes. */
    @Bean
    ApplicationRunner demoStartup(DemoService demo, JdbcClient jdbc) {
        return args -> {
            Boolean installed = jdbc.sql("select to_regprocedure('demo_reset()') is not null")
                    .query(Boolean.class)
                    .single();
            if (!Boolean.TRUE.equals(installed)) {
                throw new IllegalStateException(
                        "demo_reset() is missing: the demo profile must migrate with classpath:db/demo as well");
            }
            demo.prepareAtStartup();
        };
    }

    @Bean
    DemoSchedule demoSchedule(DemoService demo) {
        return new DemoSchedule(demo);
    }

    @Bean
    FilterRegistrationBean<DemoWriteLimitFilter> demoWriteLimit(
            DemoProperties properties, Clock clock, Problems problems) {
        FilterRegistrationBean<DemoWriteLimitFilter> registration =
                new FilterRegistrationBean<>(new DemoWriteLimitFilter(properties.writesPerMinute(), clock, problems));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20); // after the proxy gate, before sessions and security
        registration.addUrlPatterns("/api/*");
        return registration;
    }

    static final class DemoSchedule {

        private final DemoService demo;

        DemoSchedule(DemoService demo) {
            this.demo = demo;
        }

        @Scheduled(cron = "${ward-admissions.demo.reset-cron}", zone = "${ward-admissions.hospital.zone}")
        void reset() {
            try {
                demo.resetOnSchedule();
                log.info("Demo reset on schedule");
            } catch (RuntimeException e) {
                log.warn("Scheduled demo reset failed; it will be tried again at the next run", e);
            }
        }
    }
}
