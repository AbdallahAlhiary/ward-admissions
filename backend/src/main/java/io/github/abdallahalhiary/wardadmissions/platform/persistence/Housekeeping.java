package io.github.abdallahalhiary.wardadmissions.platform.persistence;

import io.github.abdallahalhiary.wardadmissions.auth.application.AuthenticationService;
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
 * Hourly cleanup of short-lived rows: idempotency keys only need to outlive a client's retries (one day), and sign-in
 * attempt counters only their window (kept one day too, for the record). Expired sessions are removed by Spring
 * Session's own job, set to hourly as well ({@code spring.session.jdbc.cleanup-cron}), so that an idle service lets a
 * serverless database suspend. A failed run (database unreachable) is logged and retried at the next run.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "ward-admissions.housekeeping.enabled", havingValue = "true", matchIfMissing = true)
public class Housekeeping {

    static final Duration RETENTION = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(Housekeeping.class);

    private final JdbcIdempotencyStore idempotency;
    private final AuthenticationService authentication;
    private final Clock clock;

    public Housekeeping(JdbcIdempotencyStore idempotency, AuthenticationService authentication, Clock clock) {
        this.idempotency = idempotency;
        this.authentication = authentication;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    public void purge() {
        try {
            int keys = idempotency.purgeOlderThan(clock.instant().minus(RETENTION));
            int counters = authentication.purgeThrottleOlderThan(clock.instant().minus(RETENTION));
            if (keys + counters > 0) {
                log.info("purged {} idempotency records and {} sign-in counters", keys, counters);
            }
        } catch (RuntimeException e) {
            log.warn("housekeeping failed; will retry at the next run: {}", e.toString());
        }
    }
}
