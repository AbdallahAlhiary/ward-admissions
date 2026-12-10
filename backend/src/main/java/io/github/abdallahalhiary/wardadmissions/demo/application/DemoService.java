package io.github.abdallahalhiary.wardadmissions.demo.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.access.domain.ClinicalAccessPolicy;
import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditAction;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRule;
import io.github.abdallahalhiary.wardadmissions.shared.domain.BusinessRuleException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Puts the demo back to its starting state: every table emptied and seeded again, in one transaction, so a visitor
 * sees either the old data or the new, never half of each. Runs on a schedule, at startup when the database is empty
 * or its data is older than {@code maximumAge}, and when the demo administrator asks (at most once per {@code minimumInterval}, so the button cannot be
 * used to keep the database busy). Every session ends with a reset, because the accounts are created again.
 *
 * <p>The startup check matters on a free host that puts the service to sleep: a sleeping service misses its scheduled
 * resets, and without it a visitor arriving after a quiet week would find a week-old hospital.
 */
public final class DemoService {

    public enum Trigger {
        STARTUP,
        SCHEDULE,
        ADMINISTRATOR
    }

    public record Status(List<DemoAccount> accounts, Instant lastReset) {}

    private final UseCaseSupport support;
    private final DemoData data;
    private final DemoSeeder seeder;
    private final String password;
    private final Duration minimumInterval;
    private final Duration maximumAge;
    private final AtomicReference<Instant> lastReset = new AtomicReference<>();

    public DemoService(
            UseCaseSupport support,
            DemoData data,
            DemoSeeder seeder,
            String password,
            Duration minimumInterval,
            Duration maximumAge) {
        this.support = support;
        this.data = data;
        this.seeder = seeder;
        this.password = password;
        this.minimumInterval = minimumInterval;
        this.maximumAge = maximumAge;
    }

    public Status status() {
        return new Status(DemoSeeder.accounts(), lastReset.get());
    }

    /** Seeds an empty database, and resets one whose data is older than {@code maximumAge}. */
    public void prepareAtStartup() {
        boolean empty = support.inTransaction(data::empty);
        Instant previous = support.inTransaction(data::lastReset).orElse(null);
        if (empty || isStale(previous, support.now(), maximumAge)) {
            reset(Trigger.STARTUP);
        } else {
            lastReset.compareAndSet(null, previous);
        }
    }

    /** No reset on record, or the last one is more than {@code maximumAge} before {@code now}. */
    static boolean isStale(Instant lastReset, Instant now, Duration maximumAge) {
        return lastReset == null || lastReset.plus(maximumAge).isBefore(now);
    }

    public void resetOnSchedule() {
        reset(Trigger.SCHEDULE);
    }

    public void resetBy(StaffId actorId) {
        support.execute(actorId, actor -> {
            requireRole(actor, ClinicalAccessPolicy::canAdminister, "reset the demo");
            return null;
        });
        Instant previous = lastReset.get();
        if (previous != null && previous.plus(minimumInterval).isAfter(support.now())) {
            throw new BusinessRuleException(
                    BusinessRule.DEMO_RESET_TOO_SOON,
                    "the demo was reset less than " + minimumInterval.toMinutes() + " minutes ago");
        }
        reset(Trigger.ADMINISTRATOR);
    }

    private void reset(Trigger trigger) {
        Instant now = support.now();
        support.inTransaction(() -> {
            data.wipe();
            StaffId admin = seeder.seed(password, now, support.zone());
            support.audit(admin, AuditAction.DEMO_RESET, "demo", "demo", null, Map.of("trigger", trigger.name()));
            return null;
        });
        lastReset.set(now);
    }
}
