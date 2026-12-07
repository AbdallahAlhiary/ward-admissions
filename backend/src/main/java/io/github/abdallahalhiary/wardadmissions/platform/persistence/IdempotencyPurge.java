package io.github.abdallahalhiary.wardadmissions.platform.persistence;

import io.github.abdallahalhiary.wardadmissions.shared.infrastructure.JdbcIdempotencyStore;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Idempotency keys only need to outlive a client's retries, so records older than a day are deleted every hour. A
 * failed run (for example while the database is unreachable) is logged and retried at the next run.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "ward-admissions.idempotency.purge-enabled", havingValue = "true", matchIfMissing = true)
public class IdempotencyPurge {

    static final Duration RETENTION = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(IdempotencyPurge.class);

    private final JdbcIdempotencyStore store;
    private final Clock clock;

    public IdempotencyPurge(JdbcIdempotencyStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    public void purge() {
        try {
            int deleted = store.purgeOlderThan(clock.instant().minus(RETENTION));
            if (deleted > 0) {
                log.info("purged {} expired idempotency records", deleted);
            }
        } catch (RuntimeException e) {
            log.warn("idempotency purge failed; will retry at the next run: {}", e.toString());
        }
    }
}
