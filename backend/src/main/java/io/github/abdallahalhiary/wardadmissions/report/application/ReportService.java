package io.github.abdallahalhiary.wardadmissions.report.application;

import static io.github.abdallahalhiary.wardadmissions.access.application.CareAccess.requireRole;

import io.github.abdallahalhiary.wardadmissions.report.application.ReportTable.Column;
import io.github.abdallahalhiary.wardadmissions.report.application.ReportTable.Kind;
import io.github.abdallahalhiary.wardadmissions.shared.application.UseCaseSupport;
import io.github.abdallahalhiary.wardadmissions.shared.domain.NotFoundException;
import io.github.abdallahalhiary.wardadmissions.staff.domain.Role;
import io.github.abdallahalhiary.wardadmissions.staff.domain.StaffId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * Operational reports computed from the stored data at the moment they are requested. They contain counts, durations
 * and rates per ward, day or procedure type, never patient names or numbers, so administrators may read them.
 * Administrators and doctors can run every report.
 */
public final class ReportService {

    public enum Name {
        OCCUPANCY,
        ADMISSIONS,
        LENGTH_OF_STAY,
        PROCEDURES,
        OUTSTANDING_PROCEDURES,
        UTILIZATION;

        public static Name parse(String text) {
            try {
                return valueOf(text.toUpperCase(Locale.ROOT).replace('-', '_'));
            } catch (IllegalArgumentException | NullPointerException e) {
                throw new NotFoundException("report", text);
            }
        }

        public String slug() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    private final UseCaseSupport support;
    private final ReportQueries queries;

    public ReportService(UseCaseSupport support, ReportQueries queries) {
        this.support = support;
        this.queries = queries;
    }

    public ReportTable run(StaffId actorId, Name name, LocalDate from, LocalDate to) {
        return support.execute(actorId, actor -> {
            requireRole(actor, s -> s.active() && s.role() != Role.NURSE, "run reports");
            Instant now = support.now();
            ReportPeriod period = ReportPeriod.of(from, to, support.zone(), LocalDate.ofInstant(now, support.zone()));
            return switch (name) {
                case OCCUPANCY ->
                    snapshot(
                            name,
                            "Current bed occupancy",
                            now,
                            List.of(
                                    text("ward", "Ward"),
                                    text("wardName", "Ward name"),
                                    integer("beds", "Beds"),
                                    integer("occupied", "Occupied"),
                                    integer("outOfService", "Out of service"),
                                    integer("available", "Available"),
                                    decimal("occupancyPercent", "Occupancy %")),
                            queries.occupancy(),
                            List.of(
                                    "As at the time generated. Available = beds - occupied - out of service.",
                                    "Occupancy % = occupied / beds in service x 100."));
                case ADMISSIONS ->
                    table(
                            name,
                            "Admissions and discharges by day",
                            period,
                            now,
                            List.of(
                                    date("day", "Day"),
                                    integer("admissions", "Admissions"),
                                    integer("discharges", "Discharges")),
                            queries.admissionsByDay(period),
                            List.of("Days are hospital calendar days (" + period.zone() + ")."));
                case LENGTH_OF_STAY ->
                    table(
                            name,
                            "Length of stay of patients discharged in the period",
                            period,
                            now,
                            List.of(
                                    text("ward", "Ward (at discharge)"),
                                    integer("discharges", "Discharges"),
                                    decimal("averageDays", "Average days"),
                                    decimal("medianDays", "Median days"),
                                    decimal("longestDays", "Longest days")),
                            queries.lengthOfStay(period),
                            List.of(
                                    "Length of stay = discharge time - admission time, in days with fractions.",
                                    "The row 'All wards' covers every discharge in the period."));
                case PROCEDURES ->
                    table(
                            name,
                            "Procedures ordered in the period",
                            period,
                            now,
                            List.of(
                                    text("code", "Code"),
                                    text("procedure", "Procedure"),
                                    integer("ordered", "Ordered"),
                                    integer("completed", "Completed"),
                                    integer("cancelled", "Cancelled"),
                                    integer("pending", "Still pending"),
                                    decimal("completionPercent", "Completed %"),
                                    decimal("medianTurnaroundMinutes", "Median minutes order to completion"),
                                    integer("completedAfterDue", "Completed after due time")),
                            queries.procedureActivity(period),
                            List.of(
                                    "Completed % = completed / (ordered - still pending) x 100.",
                                    "Turnaround is measured from the order to its completion record."));
                case OUTSTANDING_PROCEDURES ->
                    snapshot(
                            name,
                            "Outstanding procedures by ward and priority",
                            now,
                            List.of(
                                    text("ward", "Ward"),
                                    text("priority", "Priority"),
                                    integer("pending", "Pending"),
                                    integer("overdue", "Overdue"),
                                    timestamp("oldestDue", "Earliest due")),
                            queries.outstandingProcedures(now),
                            List.of("As at the time generated. Overdue = due time has passed."));
                case UTILIZATION ->
                    table(
                            name,
                            "Ward bed utilisation",
                            period,
                            now,
                            List.of(
                                    text("ward", "Ward"),
                                    integer("beds", "Beds"),
                                    decimal("bedDaysAvailable", "Bed-days available"),
                                    decimal("bedDaysOccupied", "Bed-days occupied"),
                                    decimal("utilizationPercent", "Utilisation %")),
                            queries.wardUtilization(period, now),
                            List.of(
                                    "Bed-days available = today's bed count x days in the period up to now; bed history is"
                                            + " not recorded, so beds added during the period count for all of it.",
                                    "Bed-days occupied = time patients spent in the ward's beds within the period."));
            };
        });
    }

    private static ReportTable table(
            Name name,
            String title,
            ReportPeriod period,
            Instant now,
            List<Column> columns,
            List<List<Object>> rows,
            List<String> notes) {
        return new ReportTable(name.slug(), title, period.from(), period.to(), now, columns, rows, notes);
    }

    private static ReportTable snapshot(
            Name name, String title, Instant now, List<Column> columns, List<List<Object>> rows, List<String> notes) {
        return new ReportTable(name.slug(), title, null, null, now, columns, rows, notes);
    }

    private static Column text(String key, String label) {
        return new Column(key, label, Kind.TEXT);
    }

    private static Column integer(String key, String label) {
        return new Column(key, label, Kind.INTEGER);
    }

    private static Column decimal(String key, String label) {
        return new Column(key, label, Kind.DECIMAL);
    }

    private static Column date(String key, String label) {
        return new Column(key, label, Kind.DATE);
    }

    private static Column timestamp(String key, String label) {
        return new Column(key, label, Kind.TIMESTAMP);
    }
}
