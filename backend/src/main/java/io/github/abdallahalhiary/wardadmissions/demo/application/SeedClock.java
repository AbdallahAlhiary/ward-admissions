package io.github.abdallahalhiary.wardadmissions.demo.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/**
 * The clock the demo seeder's own services read, so that the history it writes (admissions last week, a procedure
 * done yesterday) carries the times it would have had. Only the seeder moves it; the application's real services use
 * the system clock.
 */
public final class SeedClock extends Clock {

    private final ZoneId zone;
    private volatile Instant now;

    public SeedClock(ZoneId zone) {
        this.zone = zone;
        this.now = Instant.EPOCH;
    }

    void set(Instant instant) {
        now = instant;
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId newZone) {
        throw new UnsupportedOperationException("the seed clock has one zone");
    }

    @Override
    public Instant instant() {
        return now;
    }
}
