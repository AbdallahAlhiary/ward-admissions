package io.github.abdallahalhiary.wardadmissions.report.application;

import io.github.abdallahalhiary.wardadmissions.shared.domain.Checks;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * A reporting period in hospital dates, both days included. A day is the hospital's calendar day, so an admission at
 * 00:30 Amman time counts on that Amman day, whatever UTC says.
 */
public record ReportPeriod(LocalDate from, LocalDate to, ZoneId zone) {

    public static final int MAX_DAYS = 366;

    public static ReportPeriod of(LocalDate from, LocalDate to, ZoneId zone, LocalDate today) {
        LocalDate end = to == null ? today : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        Checks checks = Checks.start();
        checks.require(!end.isBefore(start), "to", "must not be before from");
        checks.require(
                ChronoUnit.DAYS.between(start, end) < MAX_DAYS, "to", "a period is at most " + MAX_DAYS + " days");
        checks.require(!start.isBefore(LocalDate.of(2000, 1, 1)), "from", "must be in 2000 or later");
        checks.throwIfInvalid();
        return new ReportPeriod(start, end, zone);
    }

    public Instant start() {
        return from.atStartOfDay(zone).toInstant();
    }

    /** The first instant after the period. */
    public Instant end() {
        return to.plusDays(1).atStartOfDay(zone).toInstant();
    }
}
