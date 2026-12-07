package io.github.abdallahalhiary.wardadmissions.concurrency;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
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
 * <p>The in-memory store serialises transactions, so these tests prove the services check the rules inside the
 * transaction (after locking) rather than before it. The PostgreSQL row locks behind the same contract are proven by
 * {@code BedAllocationLockingTest} and {@code SchemaConstraintsTest}.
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
        List<BedId> beds = h.store.read(() -> h.admissionRepo.findActiveInWard(h.med)).stream()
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
            h.admissions.changeExpectedDischarge(h.drHaddad, id, 0, h.today().plusDays(1 + i));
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
