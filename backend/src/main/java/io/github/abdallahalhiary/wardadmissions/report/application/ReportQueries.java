package io.github.abdallahalhiary.wardadmissions.report.application;

import java.time.Instant;
import java.util.List;

/** Aggregate queries over the stored data. Each returns rows in the column order of its report. */
public interface ReportQueries {

    List<List<Object>> occupancy();

    List<List<Object>> admissionsByDay(ReportPeriod period);

    List<List<Object>> lengthOfStay(ReportPeriod period);

    List<List<Object>> procedureActivity(ReportPeriod period);

    List<List<Object>> outstandingProcedures(Instant now);

    List<List<Object>> wardUtilization(ReportPeriod period, Instant now);
}
