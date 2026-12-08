package io.github.abdallahalhiary.wardadmissions.report.infrastructure;

import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.instant;
import static io.github.abdallahalhiary.wardadmissions.platform.persistence.Rows.utc;

import io.github.abdallahalhiary.wardadmissions.report.application.ReportPeriod;
import io.github.abdallahalhiary.wardadmissions.report.application.ReportQueries;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The report queries. Each is one statement, so each report is one consistent snapshot. Hospital days are computed in
 * SQL with {@code at time zone}, and periods are passed as instants so the indexes on the time columns apply.
 */
public final class JdbcReportQueries implements ReportQueries {

    private final JdbcClient jdbc;

    public JdbcReportQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<List<Object>> occupancy() {
        return jdbc.sql("""
                        select w.code, w.name,
                               count(b.id) as beds,
                               (select count(*) from bed_stay s join admission a on a.id = s.admission_id
                                 where s.ward_id = w.id and s.ended_at is null and a.status = 'ACTIVE') as occupied,
                               count(b.id) filter (where b.status = 'OUT_OF_SERVICE') as out_of_service
                          from ward w left join bed b on b.ward_id = w.id
                         where w.active
                         group by w.id, w.code, w.name
                         order by w.code""")
                .query((rs, row) -> {
                    long beds = rs.getLong("beds");
                    long occupied = rs.getLong("occupied");
                    long out = rs.getLong("out_of_service");
                    return row(
                            rs.getString("code"),
                            rs.getString("name"),
                            beds,
                            occupied,
                            out,
                            beds - occupied - out,
                            percent(occupied, beds - out));
                })
                .list();
    }

    @Override
    public List<List<Object>> admissionsByDay(ReportPeriod p) {
        return jdbc.sql("""
                        select d.day, coalesce(ad.n, 0) as admissions, coalesce(dc.n, 0) as discharges
                          from (select g::date as day from generate_series(:from::date, :to::date, interval '1 day') g) d
                          left join (select (admitted_at at time zone :zone)::date as day, count(*) as n
                                       from admission where admitted_at >= :start and admitted_at < :end
                                      group by 1) ad using (day)
                          left join (select (discharged_at at time zone :zone)::date as day, count(*) as n
                                       from admission where discharged_at >= :start and discharged_at < :end
                                      group by 1) dc using (day)
                         order by d.day""")
                .params(period(p))
                .query((rs, row) -> row(
                        rs.getObject("day", java.time.LocalDate.class),
                        rs.getLong("admissions"),
                        rs.getLong("discharges")))
                .list();
    }

    @Override
    public List<List<Object>> lengthOfStay(ReportPeriod p) {
        return jdbc.sql("""
                        with discharged as (
                            select extract(epoch from (a.discharged_at - a.admitted_at)) / 86400.0 as days,
                                   (select s.ward_id from bed_stay s where s.admission_id = a.id
                                     order by s.seq desc limit 1) as ward_id
                              from admission a
                             where a.status = 'DISCHARGED' and a.discharged_at >= :start and a.discharged_at < :end)
                        select coalesce(w.code, 'All wards') as ward, count(*) as discharges, avg(d.days) as average,
                               percentile_cont(0.5) within group (order by d.days) as median, max(d.days) as longest,
                               grouping(w.code) as total_row
                          from discharged d join ward w on w.id = d.ward_id
                         group by grouping sets ((w.code), ())
                         order by grouping(w.code), w.code""")
                .params(period(p))
                .query((rs, row) -> row(
                        rs.getString("ward"),
                        rs.getLong("discharges"),
                        decimal(rs, "average"),
                        decimal(rs, "median"),
                        decimal(rs, "longest")))
                .list();
    }

    @Override
    public List<List<Object>> procedureActivity(ReportPeriod p) {
        return jdbc.sql("""
                        select o.code, t.name, count(*) as ordered,
                               count(*) filter (where o.status = 'COMPLETED') as completed,
                               count(*) filter (where o.status = 'CANCELLED') as cancelled,
                               count(*) filter (where o.status = 'PENDING') as pending,
                               percentile_cont(0.5) within group (order by extract(epoch from (o.closed_at - o.ordered_at)) / 60.0)
                                   filter (where o.status = 'COMPLETED') as median_minutes,
                               count(*) filter (where o.status = 'COMPLETED' and o.closed_at > o.due_at) as late
                          from procedure_order o join procedure_type t on t.code = o.code
                         where o.ordered_at >= :start and o.ordered_at < :end
                         group by o.code, t.name
                         order by o.code""")
                .params(period(p))
                .query((rs, row) -> {
                    long ordered = rs.getLong("ordered");
                    long completed = rs.getLong("completed");
                    long pending = rs.getLong("pending");
                    return row(
                            rs.getString("code"),
                            rs.getString("name"),
                            ordered,
                            completed,
                            rs.getLong("cancelled"),
                            pending,
                            percent(completed, ordered - pending),
                            decimal(rs, "median_minutes"),
                            rs.getLong("late"));
                })
                .list();
    }

    @Override
    public List<List<Object>> outstandingProcedures(Instant now) {
        return jdbc.sql("""
                        select w.code, o.priority, count(*) as pending,
                               count(*) filter (where o.due_at < :now) as overdue, min(o.due_at) as oldest_due
                          from procedure_order o
                          join bed_stay s on s.admission_id = o.admission_id and s.ended_at is null
                          join ward w on w.id = s.ward_id
                         where o.status = 'PENDING'
                         group by w.code, o.priority
                         order by w.code, case o.priority when 'STAT' then 0 when 'URGENT' then 1 else 2 end""")
                .param("now", utc(now))
                .query((rs, row) -> row(
                        rs.getString("code"),
                        rs.getString("priority"),
                        rs.getLong("pending"),
                        rs.getLong("overdue"),
                        instant(rs, "oldest_due")))
                .list();
    }

    @Override
    public List<List<Object>> wardUtilization(ReportPeriod p, Instant now) {
        return jdbc.sql("""
                        with bounds as (select cast(:start as timestamptz) as s,
                                               least(cast(:end as timestamptz), cast(:now as timestamptz)) as e)
                        select w.code,
                               (select count(*) from bed b where b.ward_id = w.id) as beds,
                               greatest(extract(epoch from (bounds.e - bounds.s)), 0) / 86400.0 as days,
                               coalesce((select sum(greatest(extract(epoch from (
                                                   least(coalesce(st.ended_at, bounds.e), bounds.e)
                                                   - greatest(st.started_at, bounds.s))), 0))
                                           from bed_stay st
                                          where st.ward_id = w.id and st.started_at < bounds.e
                                            and coalesce(st.ended_at, 'infinity') > bounds.s), 0) / 86400.0 as occupied
                          from ward w cross join bounds
                         where w.active
                         order by w.code""")
                .params(period(p))
                .param("now", utc(now))
                .query((rs, row) -> {
                    long beds = rs.getLong("beds");
                    BigDecimal days = rs.getBigDecimal("days");
                    BigDecimal available = days.multiply(BigDecimal.valueOf(beds));
                    BigDecimal occupied = rs.getBigDecimal("occupied");
                    return row(
                            rs.getString("code"),
                            beds,
                            available.setScale(1, RoundingMode.HALF_UP),
                            occupied.setScale(1, RoundingMode.HALF_UP),
                            available.signum() == 0
                                    ? null
                                    : occupied.multiply(BigDecimal.valueOf(100))
                                            .divide(available, 1, RoundingMode.HALF_UP));
                })
                .list();
    }

    private static java.util.Map<String, Object> period(ReportPeriod p) {
        return java.util.Map.of(
                "from", p.from(),
                "to", p.to(),
                "zone", p.zone().getId(),
                "start", utc(p.start()),
                "end", utc(p.end()));
    }

    private static List<Object> row(Object... cells) {
        return new ArrayList<>(Arrays.asList(cells));
    }

    private static BigDecimal percent(long part, long whole) {
        return whole <= 0
                ? null
                : BigDecimal.valueOf(part * 100L).divide(BigDecimal.valueOf(whole), 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal decimal(ResultSet rs, String column) throws SQLException {
        BigDecimal value = rs.getBigDecimal(column);
        return value == null ? null : value.setScale(1, RoundingMode.HALF_UP);
    }
}
