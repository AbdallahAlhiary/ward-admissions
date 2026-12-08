package io.github.abdallahalhiary.wardadmissions.report.application;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Writes a {@link ReportTable} as a downloadable file. The steps are fixed here (start, header, each row, end) and each
 * format fills them in: a template method, as the original Smart Care exporters were. Cells are rendered the same way
 * in every format: decimals with one digit, dates as ISO dates, times as hospital local time.
 */
public abstract class ReportExporter {

    private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    public enum Format {
        CSV("text/csv", "csv"),
        TEXT("text/plain", "txt"),
        XML("application/xml", "xml");

        public final String mediaType;
        public final String extension;

        Format(String mediaType, String extension) {
            this.mediaType = mediaType;
            this.extension = extension;
        }
    }

    public static ReportExporter of(Format format, ZoneId zone) {
        return switch (format) {
            case CSV -> new CsvReportExporter(zone);
            case TEXT -> new TextReportExporter(zone);
            case XML -> new XmlReportExporter(zone);
        };
    }

    private final ZoneId zone;

    protected ReportExporter(ZoneId zone) {
        this.zone = zone;
    }

    public final byte[] export(ReportTable report) {
        StringBuilder out = new StringBuilder();
        begin(report, out);
        header(report.columns(), out);
        for (List<Object> row : report.rows()) {
            row(report.columns(), row, out);
        }
        end(report, out);
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** A snapshot is named after the hospital date it was taken on, a period report after its dates. */
    public static String fileName(ReportTable report, Format format, ZoneId zone) {
        String period = report.from() == null
                ? LocalDate.ofInstant(report.generatedAt(), zone).toString()
                : report.from() + "_" + report.to();
        return report.name() + "_" + period + "." + format.extension;
    }

    protected abstract void begin(ReportTable report, StringBuilder out);

    protected abstract void header(List<ReportTable.Column> columns, StringBuilder out);

    protected abstract void row(List<ReportTable.Column> columns, List<Object> cells, StringBuilder out);

    protected abstract void end(ReportTable report, StringBuilder out);

    /** One cell as text, the same in every format. Null is an empty string. */
    protected final String render(Object value) {
        return switch (value) {
            case null -> "";
            case BigDecimal d -> d.toPlainString();
            case Instant i -> LOCAL_TIME.format(i.atZone(zone));
            case LocalDate d -> d.toString();
            default -> value.toString();
        };
    }

    protected final String period(ReportTable report) {
        return report.from() == null ? "as at " + render(report.generatedAt()) : report.from() + " to " + report.to();
    }

    protected final ZoneId zone() {
        return zone;
    }
}
