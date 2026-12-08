package io.github.abdallahalhiary.wardadmissions.patient.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.application.CareAccess;
import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmissionRepository;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.BedStay;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.patient.domain.HospitalNumber;
import io.github.abdallahalhiary.wardadmissions.patient.domain.NameKey;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Patient;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientDetails;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.patient.domain.Sex;
import io.github.abdallahalhiary.wardadmissions.procedure.application.ProcedureOrderRepository;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.shared.application.Directory;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import io.github.abdallahalhiary.wardadmissions.shared.domain.Versioned;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

public final class PatientService {

    static final int SEARCH_LIMIT = 20;

    private final UseCaseSupport support;
    private final PatientRepository patients;
    private final AdmissionRepository admissions;
    private final ProcedureOrderRepository orders;
    private final CareAccess access;

    public PatientService(
            UseCaseSupport support,
            PatientRepository patients,
            AdmissionRepository admissions,
            ProcedureOrderRepository orders) {
        this.support = support;
        this.patients = patients;
        this.admissions = admissions;
        this.orders = orders;
        this.access = new CareAccess(admissions);
    }

    /**
     * Registers a patient. If someone with the same name (ignoring case, accents and spacing) and date of birth is
     * already registered, the request is refused with {@link BusinessRule#POSSIBLE_DUPLICATE_PATIENT} naming their
     * hospital numbers, unless the caller has confirmed this is a different person.
     */
    public PatientId register(StaffId actorId, IdempotencyKey key, RegisterPatient command) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canRegisterAndSearchPatients, "register patients");
            PatientDetails details = details(
                    command.givenName(), command.familyName(), command.dateOfBirth(), command.sex(), command.phone());
            return new PatientId(support.idempotency()
                    .once(actor.id(), key, "register-patient", command, support.now(), () -> {
                        patients.lockRegistration(details.nameKey(), details.dateOfBirth());
                        List<Patient> matches =
                                patients.findByNameKeyAndBirthDate(details.nameKey(), details.dateOfBirth());
                        if (!matches.isEmpty() && !command.confirmedNotDuplicate()) {
                            throw new BusinessRuleException(
                                    BusinessRule.POSSIBLE_DUPLICATE_PATIENT,
                                    "a patient with this name and date of birth is already registered: "
                                            + matches.stream()
                                                    .map(p -> p.hospitalNumber().value())
                                                    .sorted()
                                                    .collect(Collectors.joining(", ")));
                        }
                        Patient patient = Patient.register(patients.nextHospitalNumber(), details, support.now());
                        patients.insert(patient);
                        support.audit(
                                actor,
                                AuditAction.PATIENT_REGISTERED,
                                "patient",
                                patient.id(),
                                patient.id(),
                                Map.of(
                                        "hospitalNumber",
                                        patient.hospitalNumber().value(),
                                        "confirmedNotDuplicate",
                                        String.valueOf(!matches.isEmpty())));
                        return patient.id().value();
                    }));
        });
    }

    /**
     * Finds patients by hospital number (exact) or by name (every word must appear). Demographics only; any doctor or
     * nurse may search, so they can avoid registering someone twice.
     */
    public List<PatientSummary> search(StaffId actorId, String query) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canRegisterAndSearchPatients, "search patients");
            String text = query == null ? "" : query.strip();
            if (text.toUpperCase(java.util.Locale.ROOT).startsWith("WA-")) {
                return patients.findByHospitalNumber(HospitalNumber.parse(text)).stream()
                        .map(PatientSummary::of)
                        .toList();
            }
            NameKey key = NameKey.of(text, "");
            if (key.value().length() < 2) {
                throw ValidationException.of("query", "enter at least two letters of the name, or a hospital number");
            }
            return patients.searchByName(key, SEARCH_LIMIT).stream()
                    .map(PatientSummary::of)
                    .toList();
        });
    }

    public void changeDetails(
            StaffId actorId,
            PatientId patientId,
            long expectedVersion,
            String givenName,
            String familyName,
            LocalDate dateOfBirth,
            Sex sex,
            String phone) {
        support.execute(actorId, actor -> {
            Patient current = patients.lock(patientId);
            access.requirePatientRecord(actor, patientId, "change patient details");
            Versioned.requireVersion("patient", patientId, expectedVersion, current.version());
            PatientDetails details = details(givenName, familyName, dateOfBirth, sex, phone);
            List<String> changed = changedFields(current.details(), details);
            if (changed.isEmpty()) {
                return null;
            }
            patients.update(current.withDetails(details));
            support.audit(
                    actor,
                    AuditAction.PATIENT_DETAILS_CHANGED,
                    "patient",
                    patientId,
                    patientId,
                    Map.of("fields", String.join(",", changed)));
            return null;
        });
    }

    /** The full record. Every successful read is written to the audit trail. */
    public PatientRecord record(StaffId actorId, PatientId patientId) {
        return support.execute(actorId, actor -> {
            Patient patient =
                    patients.findById(patientId).orElseThrow(() -> new NotFoundException("patient", patientId));
            access.requirePatientRecord(actor, patientId, "view patient record");
            List<Admission> history = admissions.findByPatient(patientId);
            List<ProcedureOrder> procedures = new ArrayList<>();
            history.forEach(a -> procedures.addAll(orders.findByAdmission(a.id())));
            procedures.sort(Comparator.comparing(ProcedureOrder::orderedAt));
            support.audit(actor, AuditAction.PATIENT_RECORD_VIEWED, "patient", patientId, patientId, Map.of());
            return new PatientRecord(patient, history, procedures, labelsFor(history, procedures));
        });
    }

    /** Demographics of one patient, as search shows them: for registering and admitting, not the clinical record. */
    public PatientSummary summary(StaffId actorId, PatientId patientId) {
        return support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canRegisterAndSearchPatients, "search patients");
            return patients.findById(patientId)
                    .map(PatientSummary::of)
                    .orElseThrow(() -> new NotFoundException("patient", patientId));
        });
    }

    private Directory.Labels labelsFor(List<Admission> history, List<ProcedureOrder> procedures) {
        List<StaffId> staff = new ArrayList<>();
        history.forEach(a -> {
            staff.add(a.attendingDoctorId());
            staff.add(a.admittedBy());
            if (a.discharge() != null) {
                staff.add(a.discharge().by());
            }
        });
        procedures.forEach(o -> {
            staff.add(o.orderedBy());
            staff.add(o.closedBy());
        });
        return support.directory()
                .labels(
                        history.stream()
                                .flatMap(a -> a.stays().stream())
                                .map(BedStay::wardId)
                                .toList(),
                        history.stream()
                                .flatMap(a -> a.stays().stream())
                                .map(BedStay::bedId)
                                .toList(),
                        staff,
                        procedures.stream().map(ProcedureOrder::code).toList());
    }

    private PatientDetails details(String givenName, String familyName, LocalDate dateOfBirth, Sex sex, String phone) {
        return PatientDetails.of(
                givenName, familyName, dateOfBirth, sex, phone, LocalDate.ofInstant(support.now(), support.zone()));
    }

    private static List<String> changedFields(PatientDetails a, PatientDetails b) {
        TreeSet<String> changed = new TreeSet<>();
        if (!a.givenName().equals(b.givenName())) changed.add("givenName");
        if (!a.familyName().equals(b.familyName())) changed.add("familyName");
        if (!a.dateOfBirth().equals(b.dateOfBirth())) changed.add("dateOfBirth");
        if (a.sex() != b.sex()) changed.add("sex");
        if (!java.util.Objects.equals(a.phone(), b.phone())) changed.add("phone");
        return List.copyOf(changed);
    }
}
