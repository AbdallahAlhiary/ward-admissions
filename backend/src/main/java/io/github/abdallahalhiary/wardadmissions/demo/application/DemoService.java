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
 * sees either the old data or the new, never half of each. Runs on a schedule, when a demo database is found empty at
 * startup, and when the demo administrator asks (at most once per {@code minimumInterval}, so the button cannot be
 * used to keep the database busy). Every session ends with a reset, because the accounts are created again.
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
    private final AtomicReference<Instant> lastReset = new AtomicReference<>();

    public DemoService(
            UseCaseSupport support, DemoData data, DemoSeeder seeder, String password, Duration minimumInterval) {
        this.support = support;
        this.data = data;
        this.seeder = seeder;
        this.password = password;
        this.minimumInterval = minimumInterval;
    }

    public Status status() {
        return new Status(DemoSeeder.accounts(), lastReset.get());
    }

    public void seedIfEmpty() {
        boolean empty = support.inTransaction(data::empty);
        if (empty) {
            reset(Trigger.STARTUP);
        }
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
