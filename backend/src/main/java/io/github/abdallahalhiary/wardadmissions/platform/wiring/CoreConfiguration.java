package io.github.abdallahalhiary.wardadmissions.platform.wiring;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionService;
import io.github.abdallahalhiary.wardadmissions.admission.infrastructure.JdbcAdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditLog;
import io.github.abdallahalhiary.wardadmissions.audit.application.AuditService;
import io.github.abdallahalhiary.wardadmissions.audit.infrastructure.JdbcAuditLog;
import io.github.abdallahalhiary.wardadmissions.auth.application.AuthenticationService;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialPorts;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialStore;
import io.github.abdallahalhiary.wardadmissions.auth.application.LoginLimits;
import io.github.abdallahalhiary.wardadmissions.auth.application.LoginThrottle;
import io.github.abdallahalhiary.wardadmissions.auth.application.PasswordHasher;
import io.github.abdallahalhiary.wardadmissions.auth.application.SessionTerminator;
import io.github.abdallahalhiary.wardadmissions.auth.infrastructure.JdbcCredentialStore;
import io.github.abdallahalhiary.wardadmissions.auth.infrastructure.JdbcLoginThrottle;
import io.github.abdallahalhiary.wardadmissions.auth.infrastructure.JdbcSessionTerminator;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientRepository;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientService;
import io.github.abdallahalhiary.wardadmissions.patient.infrastructure.JdbcPatientRepository;
import io.github.abdallahalhiary.wardadmissions.platform.persistence.RequiredDatabaseSettings;
import io.github.abdallahalhiary.wardadmissions.platform.persistence.SpringTransactionRunner;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalog;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalogService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureService;
import io.github.abdallahalhiary.wardadmissions.procedure.infrastructure.JdbcProcedureCatalog;
import io.github.abdallahalhiary.wardadmissions.procedure.infrastructure.JdbcProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.report.application.ReportService;
import io.github.abdallahalhiary.wardadmissions.report.infrastructure.JdbcReportQueries;
import io.github.abdallahalhiary.wardadmissions.shared.application.TransactionRunner;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.infrastructure.JdbcDirectory;
import io.github.abdallahalhiary.wardadmissions.shared.infrastructure.JdbcIdempotencyStore;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.staff.infrastructure.JdbcStaffRepository;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardAdministrationService;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardRepository;
import io.github.abdallahalhiary.wardadmissions.ward.infrastructure.JdbcWardRepository;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Wires the framework-free core to its PostgreSQL adapters. This is the only place that knows both sides: services
 * receive repository interfaces, and nothing in {@code ..application..} or {@code ..domain..} imports Spring or JDBC.
 * There is exactly one implementation of each port in the running application, so PostgreSQL is the only source of
 * truth.
 */
@Configuration(proxyBeanMethods = false)
public class CoreConfiguration {

    @Bean
    static RequiredDatabaseSettings requiredDatabaseSettings() {
        return new RequiredDatabaseSettings();
    }

    @Bean
    TransactionRunner transactionRunner(PlatformTransactionManager transactionManager) {
        return new SpringTransactionRunner(transactionManager);
    }

    @Bean
    PatientRepository patientRepository(JdbcClient jdbc) {
        return new JdbcPatientRepository(jdbc);
    }

    @Bean
    StaffRepository staffRepository(JdbcClient jdbc) {
        return new JdbcStaffRepository(jdbc);
    }

    @Bean
    WardRepository wardRepository(JdbcClient jdbc) {
        return new JdbcWardRepository(jdbc);
    }

    @Bean
    AdmissionRepository admissionRepository(JdbcClient jdbc) {
        return new JdbcAdmissionRepository(jdbc);
    }

    @Bean
    ProcedureCatalog procedureCatalog(JdbcClient jdbc) {
        return new JdbcProcedureCatalog(jdbc);
    }

    @Bean
    ProcedureOrderRepository procedureOrderRepository(JdbcClient jdbc) {
        return new JdbcProcedureOrderRepository(jdbc);
    }

    @Bean
    AuditLog auditLog(JdbcClient jdbc) {
        return new JdbcAuditLog(jdbc);
    }

    @Bean
    JdbcIdempotencyStore idempotencyStore(JdbcClient jdbc) {
        return new JdbcIdempotencyStore(jdbc);
    }

    @Bean
    UseCaseSupport useCaseSupport(
            Clock clock,
            TransactionRunner transactions,
            StaffRepository staff,
            AuditLog audit,
            JdbcIdempotencyStore idempotency,
            JdbcClient jdbc) {
        return new UseCaseSupport(clock, transactions, staff, audit, idempotency, new JdbcDirectory(jdbc));
    }

    @Bean
    PatientService patientService(
            UseCaseSupport support,
            PatientRepository patients,
            AdmissionRepository admissions,
            ProcedureOrderRepository orders) {
        return new PatientService(support, patients, admissions, orders);
    }

    @Bean
    AdmissionService admissionService(
            UseCaseSupport support,
            AdmissionRepository admissions,
            PatientRepository patients,
            WardRepository wards,
            StaffRepository staff,
            ProcedureOrderRepository orders) {
        return new AdmissionService(support, admissions, patients, wards, staff, orders);
    }

    @Bean
    WardAdministrationService wardAdministrationService(
            UseCaseSupport support, WardRepository wards, AdmissionRepository admissions, PatientRepository patients) {
        return new WardAdministrationService(support, wards, admissions, patients);
    }

    @Bean
    ReportService reportService(UseCaseSupport support, JdbcClient jdbc) {
        return new ReportService(support, new JdbcReportQueries(jdbc));
    }

    @Bean
    AuditService auditService(
            UseCaseSupport support, AuditLog audit, @Value("${ward-admissions.demo.enabled:false}") boolean demo) {
        return new AuditService(support, audit, demo);
    }

    @Bean
    CredentialStore credentialStore(JdbcClient jdbc) {
        return new JdbcCredentialStore(jdbc);
    }

    @Bean
    LoginThrottle loginThrottle(JdbcClient jdbc) {
        return new JdbcLoginThrottle(jdbc);
    }

    @Bean
    SessionTerminator sessionTerminator(JdbcClient jdbc) {
        return new JdbcSessionTerminator(jdbc);
    }

    @Bean
    CredentialPorts credentialPorts(
            CredentialStore credentials, PasswordHasher hasher, SessionTerminator sessions, LoginThrottle throttle) {
        return new CredentialPorts(credentials, hasher, sessions, throttle);
    }

    @Bean
    AuthenticationService authenticationService(UseCaseSupport support, CredentialPorts ports, WardRepository wards) {
        return new AuthenticationService(
                support,
                ports.credentials(),
                ports.hasher(),
                ports.throttle(),
                ports.sessions(),
                LoginLimits.DEFAULT,
                wards);
    }

    @Bean
    StaffAdministrationService staffAdministrationService(
            UseCaseSupport support,
            StaffRepository staff,
            WardRepository wards,
            AdmissionRepository admissions,
            CredentialPorts ports) {
        return new StaffAdministrationService(support, staff, wards, admissions, ports);
    }

    @Bean
    ProcedureCatalogService procedureCatalogService(UseCaseSupport support, ProcedureCatalog catalog) {
        return new ProcedureCatalogService(support, catalog);
    }

    @Bean
    ProcedureService procedureService(
            UseCaseSupport support,
            ProcedureOrderRepository orders,
            ProcedureCatalog catalog,
            AdmissionRepository admissions,
            PatientRepository patients,
            WardRepository wards) {
        return new ProcedureService(support, orders, catalog, admissions, patients, wards);
    }
}
