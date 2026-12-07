package io.github.abdallahalhiary.wardadmissions.measurement;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.github.abdallahalhiary.wardadmissions.admission.application.AdmitPatient;
import io.github.abdallahalhiary.wardadmissions.admission.application.DischargePatient;
import io.github.abdallahalhiary.wardadmissions.admission.domain.AdmissionId;
import io.github.abdallahalhiary.wardadmissions.admission.domain.DischargeDisposition;
import io.github.abdallahalhiary.wardadmissions.patient.domain.PatientId;
import io.github.abdallahalhiary.wardadmissions.shared.application.IdempotencyKey;
import io.github.abdallahalhiary.wardadmissions.shared.domain.DomainException;
import io.github.abdallahalhiary.wardadmissions.support.Hospital;
import io.github.abdallahalhiary.wardadmissions.support.MutableClock;
import io.github.abdallahalhiary.wardadmissions.support.TestDatabase;
import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Not a correctness test. Runs a realistic mix of use cases (search, admit, view, discharge) from many concurrent
 * clients for a fixed time against PostgreSQL, through a pool sized as in production (5), in a 256 MB heap, and
 * prints throughput, latency percentiles, the peak number of pool connections in use and requests waiting, and
 * heap use. Run with {@code ./gradlew :backend:measureServiceLoad -Pclients=50 -Pseconds=30}.
 */
@Tag("measurement")
class ServiceLoadMeasurement {

    @Test
    void measure() throws Exception {
        int clients = Integer.getInteger("clients", 50);
        int seconds = Integer.getInteger("seconds", 30);
        int poolSize = Integer.getInteger("pool", 5);
        TestDatabase db = TestDatabase.get();
        HikariConfig config = new HikariConfig();
        Map<String, Object> props = db.springProperties();
        config.setJdbcUrl((String) props.get("spring.datasource.url"));
        config.setUsername((String) props.get("spring.datasource.username"));
        config.setPassword((String) props.get("spring.datasource.password"));
        config.setMaximumPoolSize(poolSize);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(10_000);
        config.setConnectionInitSql(TestDatabase.SESSION_SETTINGS);
        try (HikariDataSource pool = new HikariDataSource(config)) {
            Hospital h = new Hospital(40, 10, Hospital.START, MutableClock.HOSPITAL_ZONE, pool);
            List<PatientId> patients = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                patients.add(h.registerPatient("Patient" + i, "Load"));
            }

            List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
            Map<String, LongAdder> outcomes = new ConcurrentHashMap<>();
            AtomicInteger maxActive = new AtomicInteger();
            AtomicInteger maxWaiting = new AtomicInteger();
            long end = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
            Thread sampler = Thread.ofPlatform().daemon().start(() -> {
                while (System.nanoTime() < end) {
                    maxActive.accumulateAndGet(pool.getHikariPoolMXBean().getActiveConnections(), Math::max);
                    maxWaiting.accumulateAndGet(pool.getHikariPoolMXBean().getThreadsAwaitingConnection(), Math::max);
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            });
            long started = System.nanoTime();
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int c = 0; c < clients; c++) {
                    int client = c;
                    executor.submit(() -> {
                        int n = 0;
                        while (System.nanoTime() < end) {
                            PatientId p = patients.get((client * 7 + n++) % patients.size());
                            long t0 = System.nanoTime();
                            String outcome;
                            try {
                                switch (n % 4) {
                                    case 0 -> h.patients.search(h.drHaddad, "load");
                                    case 1 ->
                                        h.admissions.admit(
                                                h.drHaddad,
                                                IdempotencyKey.random(),
                                                new AdmitPatient(p, h.med, null, h.drHaddad, "x", h.today()));
                                    case 2 -> h.patients.record(h.drHaddad, p);
                                    default -> {
                                        AdmissionId id = h.read(() -> h.admissionRepo.findActiveByPatient(p))
                                                .map(a -> a.id())
                                                .orElse(null);
                                        if (id != null) {
                                            h.admissions.discharge(
                                                    h.drHaddad,
                                                    IdempotencyKey.random(),
                                                    new DischargePatient(
                                                            id,
                                                            h.admission(id).version(),
                                                            DischargeDisposition.HOME,
                                                            null,
                                                            true));
                                        }
                                    }
                                }
                                outcome = "OK";
                            } catch (DomainException e) {
                                outcome = e.code();
                            }
                            latencies.add(System.nanoTime() - t0);
                            outcomes.computeIfAbsent(outcome, k -> new LongAdder())
                                    .increment();
                        }
                        return null;
                    });
                }
            }
            sampler.join();
            double elapsed = (System.nanoTime() - started) / 1e9;
            List<Long> sorted = new ArrayList<>(latencies);
            Collections.sort(sorted);
            var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
            System.out.printf(
                    "MEASUREMENT clients=%d pool=%d seconds=%.1f requests=%d throughput=%.0f/s "
                            + "p50=%.1fms p95=%.1fms p99=%.1fms max=%.1fms poolActiveMax=%d waitingMax=%d "
                            + "heapUsed=%dMiB heapCommitted=%dMiB outcomes=%s%n",
                    clients,
                    poolSize,
                    elapsed,
                    sorted.size(),
                    sorted.size() / elapsed,
                    pct(sorted, 0.50),
                    pct(sorted, 0.95),
                    pct(sorted, 0.99),
                    sorted.getLast() / 1e6,
                    maxActive.get(),
                    maxWaiting.get(),
                    heap.getUsed() >> 20,
                    heap.getCommitted() >> 20,
                    outcomes);
            assertThat(outcomes).doesNotContainKey("BUSY").doesNotContainKey("STORAGE_UNAVAILABLE");
        }
    }

    static double pct(List<Long> sorted, double p) {
        return sorted.get((int) Math.min(sorted.size() - 1, Math.floor(p * sorted.size()))) / 1e6;
    }
}
