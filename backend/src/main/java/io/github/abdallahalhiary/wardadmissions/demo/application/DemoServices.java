package io.github.abdallahalhiary.wardadmissions.demo.application;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionService;
import io.github.abdallahalhiary.wardadmissions.auth.application.CredentialStore;
import io.github.abdallahalhiary.wardadmissions.auth.application.PasswordHasher;
import io.github.abdallahalhiary.wardadmissions.patient.application.PatientService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureCatalogService;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureService;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffAdministrationService;
import io.github.abdallahalhiary.wardadmissions.staff.application.StaffRepository;
import io.github.abdallahalhiary.wardadmissions.ward.application.WardAdministrationService;

/**
 * The ordinary use cases, built on the {@link SeedClock}, that the seeder drives. Going through them rather than
 * inserting rows means the demo history obeys every rule real use does, and is audited the same way.
 */
public record DemoServices(
        SeedClock clock,
        PatientService patients,
        AdmissionService admissions,
        WardAdministrationService wards,
        StaffAdministrationService staff,
        ProcedureCatalogService catalog,
        ProcedureService procedures,
        StaffRepository staffRepository,
        AdmissionRepository admissionRepository,
        ProcedureOrderRepository orderRepository,
        CredentialStore credentials,
        PasswordHasher hasher) {}
