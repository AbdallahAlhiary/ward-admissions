package io.github.abdallahalhiary.wardadmissions.report.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * A finished report: a titled table with typed cells (text, whole numbers, decimals, dates, times). Every export
 * format is produced from this one value, so CSV, text, XML and JSON always agree.
 *
 * @param notes how the figures are defined, printed with every export
 */
public record ReportTable(
        String name,
        String title,
        LocalDate from,
        LocalDate to,
        Instant generatedAt,
        List<Column> columns,
        List<List<Object>> rows,
        List<String> notes) {

    public ReportTable {
        Objects.requireNonNull(name);
        Objects.requireNonNull(title);
        columns = List.copyOf(columns);
        rows = rows.stream().map(java.util.Collections::unmodifiableList).toList();
        notes = List.copyOf(notes);
        for (List<Object> row : rows) {
            if (row.size() != columns.size()) {
                throw new IllegalArgumentException("every row has one cell per column");
            }
        }
    }

    public record Column(String key, String label, Kind kind) {}

    public enum Kind {
        TEXT,
        INTEGER,
        DECIMAL,
        DATE,
        TIMESTAMP
    }
}
