package io.github.abdallahalhiary.wardadmissions.concurrency;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.TransferPatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.Admission;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.procedure.application.OrderProcedure;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.OrderStatus;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.Priority;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrder;
import io.github.abdallahalhiary.wardadmissions.procedure.domain.ProcedureOrderId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.DomainException;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import io.github.abdallahalhiary.wardadmissions.ward.domain.BedId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;

/**
 * Many requests for the same thing at the same moment, through the real services. Each test releases all threads
 * together and then checks the invariants, not the order things happened in. Outcomes are named by the error code the
 * client would see, or "OK".
 *
 * <p>Everything runs on PostgreSQL 18 through the real JDBC adapters, with real row locks, READ COMMITTED and the
 * production lock and statement timeouts. No outcome may be {@code BUSY}: that would mean a deadlock or a lock wait
 * over 5 seconds, and the services take locks in one fixed order (patient, admission, staff, bed) precisely so that
 * neither happens. A deadlock here is a bug to investigate, not something to retry.
 */
class ConcurrentOperationsTest {

    static final int THREADS = 24;

    final Hospital h = new Hospital(10, 2);

    @RepeatedTest(5)
    void twentyFourAdmissionsForTenBedsFillEachBedOnce() throws Exception {
        List<PatientId> patients = IntStream.range(0, THREADS)
                .mapToObj(i -> h.registerPatient("Patient" + i, "Load"))
                .toList();
        Map<String, Long> outcomes = race(i -> h.admissions.admit(
                h.drHaddad,
                IdempotencyKey.random(),
                new AdmitPatient(patients.get(i), h.med, null, h.drHaddad, "x", h.today())));

        assertThat(outcomes).containsEntry("OK", 10L).containsEntry("NO_FREE_BED", 14L);
        List<BedId> beds = h.read(() -> h.admissionRepo.findActiveInWard(h.med)).stream()
                .map(Admission::currentBed)
                .toList();
        assertThat(beds).hasSize(10).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(h.medBeds);
    }

    @RepeatedTest(5)
    void twentyFourRequestsForTheSameBedAdmitOnePatient() throws Exception {
        List<PatientId> patients = IntStream.range(0, THREADS)
                .mapToObj(i -> h.registerPatient("Patient" + i, "Bed"))
                .toList();
        Map<String, Long> outcomes = race(i -> h.admissions.admit(
                h.drHaddad,
                IdempotencyKey.random(),
                new AdmitPatient(patients.get(i), h.med, h.medBeds.getFirst(), h.drHaddad, "x", h.today())));
        assertThat(outcomes).containsEntry("OK", 1L).containsEntry("BED_OCCUPIED", 23L);
    }

    @RepeatedTest(5)
    void twentyFourDoctorsAdmittingTheSamePatientCreateOneAdmission() throws Exception {
        PatientId lina = h.registerPatient("Lina", "Haddad");
        Map<String, Long> outcomes = race(i -> h.admissions.admit(
                h.drHaddad, IdempotencyKey.random(), new AdmitPatient(lina, h.med, null, h.drHaddad, "x", h.today())));
        assertThat(outcomes).containsEntry("OK", 1L).containsEntry("PATIENT_ALREADY_ADMITTED", 23L);
    }

    @RepeatedTest(5)
    void theSameRequestRetriedInParallelActsOnceAndEveryCallerGetsTheSameAnswer() throws Exception {
        PatientId lina = h.registerPatient("Lina", "Haddad");
        IdempotencyKey key = IdempotencyKey.random();
        AdmitPatient command = new AdmitPatient(lina, h.med, null, h.drHaddad, "x", h.today());
        List<AdmissionId> results = new ArrayList<>();
        Map<String, Long> outcomes = race(i -> {
            AdmissionId id = h.admissions.admit(h.drHaddad, key, command);
            synchronized (results) {
                results.add(id);
            }
            return id;
        });
        assertThat(outcomes).containsOnly(Map.entry("OK", (long) THREADS));
        assertThat(results).hasSize(THREADS).containsOnly(results.getFirst());
    }

    @RepeatedTest(5)
    void editsBasedOnTheSameVersionCannotBothWin() throws Exception {
        AdmissionId id = h.admitToMed(h.registerPatient("Lina", "Haddad"), 0);
        Map<String, Long> outcomes = race(i -> {
            // Every thread asks for a different date, none equal to the admission's current plan (today + 5), so the
            // only possible refusal is the stale version.
            h.admissions.changeExpectedDischarge(h.drHaddad, id, 0, h.today().plusDays(6 + i));
            return null;
        });
        assertThat(outcomes).containsEntry("OK", 1L).containsEntry("STALE_VERSION", 23L);
        assertThat(h.admission(id).version()).isEqualTo(1);
    }

    @RepeatedTest(10)
    void aProcedureIsNeverRecordedAsDoneAfterTheDischargeThatCancelledIt() throws Exception {
        AdmissionId id = h.admitToMed(h.registerPatient("Lina", "Haddad"), 0);
        ProcedureOrderId order = h.procedures.order(
                h.drHaddad, IdempotencyKey.random(), new OrderProcedure(id, "BLOOD-CBC", Priority.STAT, null, null));
        Map<String, Long> outcomes = race(2, i -> {
            if (i == 0) {
                h.admissions.discharge(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new DischargePatient(id, 0, DischargeDisposition.HOME, null, true));
            } else {
                h.procedures.complete(h.nurseMed, IdempotencyKey.random(), order, 0, "Done");
            }
            return null;
        });
        ProcedureOrder result = h.order(order);
        Admission admission = h.admission(id);
        assertThat(admission.isActive()).isFalse();
        if (result.status() == OrderStatus.COMPLETED) {
            // The nurse got there first; the discharge then found nothing pending.
            assertThat(result.closedAt())
                    .isBeforeOrEqualTo(admission.discharge().at());
            assertThat(outcomes).containsEntry("OK", 2L);
        } else {
            // The discharge cancelled it first; the nurse's request was refused, not applied.
            assertThat(result.status()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(outcomes).containsEntry("OK", 1L);
            assertThat(outcomes.keySet()).containsAnyOf("STALE_VERSION", "ACCESS_DENIED");
        }
    }

    @RepeatedTest(5)
    void twoDoctorsAdmittingDifferentPatientsToTheLastFreeBedAdmitOne() throws Exception {
        h.staffAdmin.assignToWard(h.admin, h.drNasser, 0, h.med);
        for (int i = 0; i < 9; i++) {
            h.admitToMed(h.registerPatient("Filler" + i, "Patient"), i);
        }
        PatientId lina = h.registerPatient("Lina", "Haddad");
        PatientId sami = h.registerPatient("Sami", "Khoury");
        BedId last = h.medBeds.get(9);
        Map<String, Long> outcomes = race(
                2,
                i -> h.admissions.admit(
                        i == 0 ? h.drHaddad : h.drNasser,
                        IdempotencyKey.random(),
                        new AdmitPatient(
                                i == 0 ? lina : sami,
                                h.med,
                                i == 0 ? last : null,
                                i == 0 ? h.drHaddad : h.drNasser,
                                "x",
                                h.today())));

        // One gets the bed. The other is told the ward is full or that the bed is taken, depending on whether it
        // named the bed or asked for any free one.
        assertThat(outcomes).containsEntry("OK", 1L);
        assertThat(outcomes.keySet()).doesNotContain("BUSY");
        assertThat(h.occupiedBeds()).hasSize(10).contains(last);
    }

    @RepeatedTest(5)
    void theSameKeyUsedForDifferentRequestsAtOnceActsForExactlyOne() throws Exception {
        List<PatientId> patients = IntStream.range(0, THREADS)
                .mapToObj(i -> h.registerPatient("Patient" + i, "Key"))
                .toList();
        IdempotencyKey key = IdempotencyKey.random();
        Map<String, Long> outcomes = race(i -> h.admissions.admit(
                h.drHaddad, key, new AdmitPatient(patients.get(i), h.med, null, h.drHaddad, "x", h.today())));

        assertThat(outcomes).containsEntry("OK", 1L).containsEntry("IDEMPOTENCY_KEY_REUSED", (long) THREADS - 1);
        assertThat(h.occupiedBeds()).hasSize(1);
    }

    @RepeatedTest(5)
    void aTransferAndADischargeOfTheSamePatientCannotBothApply() throws Exception {
        AdmissionId id = h.admitToMed(h.registerPatient("Lina", "Haddad"), 0);
        Map<String, Long> outcomes = race(2, i -> {
            if (i == 0) {
                h.admissions.transfer(
                        h.drHaddad, IdempotencyKey.random(), new TransferPatient(id, 0, h.med, h.medBeds.get(1), "x"));
            } else {
                h.admissions.discharge(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new DischargePatient(id, 0, DischargeDisposition.HOME, null, false));
            }
            return null;
        });

        // Whichever loses is refused: a discharge that comes second finds a newer version; a transfer that comes
        // second finds the admission closed (that answer comes first because the doctor may still read it).
        assertThat(outcomes).containsEntry("OK", 1L).hasSize(2);
        assertThat(outcomes.keySet()).containsAnyOf("STALE_VERSION", "ADMISSION_NOT_ACTIVE");
        Admission a = h.admission(id);
        assertThat(a.version()).isEqualTo(1);
        if (a.isActive()) {
            assertThat(a.stays()).hasSize(2);
            assertThat(h.occupiedBeds()).containsExactly(h.medBeds.get(1));
        } else {
            assertThat(a.stays()).hasSize(1);
            assertThat(h.occupiedBeds()).isEmpty();
        }
    }

    @RepeatedTest(5)
    void twoTransfersIntoTheSameBedMoveOnePatient() throws Exception {
        AdmissionId lina = h.admitToMed(h.registerPatient("Lina", "Haddad"), 0);
        AdmissionId sami = h.admitToMed(h.registerPatient("Sami", "Khoury"), 1);
        BedId target = h.medBeds.get(2);
        Map<String, Long> outcomes = race(2, i -> {
            h.admissions.transfer(
                    h.drHaddad,
                    IdempotencyKey.random(),
                    new TransferPatient(i == 0 ? lina : sami, 0, h.med, target, "x"));
            return null;
        });

        assertThat(outcomes).containsEntry("OK", 1L).containsEntry("BED_OCCUPIED", 1L);
        assertThat(h.occupiedBeds()).hasSize(2).contains(target);
    }

    /**
     * Every kind of change at once, on overlapping patients and beds: admissions, transfers in both directions
     * between wards, discharges and procedure orders. Whatever the interleaving, no request may deadlock or time out
     * waiting for a lock, and the stored state must satisfy every invariant.
     */
    @RepeatedTest(5)
    void aMixedWorkloadNeverDeadlocks() throws Exception {
        h.staffAdmin.assignToWard(h.admin, h.drNasser, 0, h.surg);
        List<AdmissionId> admitted = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            admitted.add(h.admitToMed(h.registerPatient("Resident" + i, "Mixed"), i));
        }
        List<PatientId> waiting = IntStream.range(0, 6)
                .mapToObj(i -> h.registerPatient("Waiting" + i, "Mixed"))
                .toList();
        Map<String, Long> outcomes = race(i -> switch (i % 4) {
            case 0 ->
                h.admissions.admit(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new AdmitPatient(waiting.get(i / 4 % 6), h.med, null, h.drHaddad, "x", h.today()));
            case 1 -> {
                AdmissionId id = admitted.get(i / 4 % 6);
                h.admissions.transfer(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new TransferPatient(id, h.admission(id).version(), h.surg, null, "x"));
                yield null;
            }
            case 2 -> {
                AdmissionId id = admitted.get((i / 4 + 3) % 6);
                h.admissions.discharge(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new DischargePatient(id, h.admission(id).version(), DischargeDisposition.HOME, null, true));
                yield null;
            }
            default ->
                h.procedures.order(
                        h.drHaddad,
                        IdempotencyKey.random(),
                        new OrderProcedure(admitted.get(i / 4 % 6), "XRAY-CHEST", Priority.ROUTINE, null, null));
        });

        assertThat(outcomes.keySet()).doesNotContain("BUSY");
        assertThat(outcomes).containsKey("OK");
        List<Admission> active = h.read(() -> {
            List<Admission> all = new ArrayList<>(h.admissionRepo.findActiveInWard(h.med));
            all.addAll(h.admissionRepo.findActiveInWard(h.surg));
            return all;
        });
        assertThat(active).extracting(Admission::currentBed).doesNotHaveDuplicates();
        assertThat(active).extracting(Admission::patientId).doesNotHaveDuplicates();
    }

    Map<String, Long> race(Function<Integer, Object> attempt) throws Exception {
        return race(THREADS, attempt);
    }

    static Map<String, Long> race(int threads, Function<Integer, Object> attempt) throws Exception {
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int n = i;
                Callable<String> task = () -> {
                    ready.countDown();
                    go.await();
                    try {
                        attempt.apply(n);
                        return "OK";
                    } catch (DomainException e) {
                        return e.code();
                    }
                };
                futures.add(pool.submit(task));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<String> results = new ArrayList<>();
            for (Future<String> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            return results.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        }
    }
}
