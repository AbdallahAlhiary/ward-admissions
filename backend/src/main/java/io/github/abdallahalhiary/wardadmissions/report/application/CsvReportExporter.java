package io.github.abdallahalhiary.wardadmissions.report.application;

import java.time.ZoneId;
import java.util.List;

/**
 * RFC 4180 CSV with a header row and CRLF line ends. Text cells that a spreadsheet would run as a formula (starting
 * with {@code = + - @}, tab or carriage return) get a leading apostrophe; numbers are written as they are.
 */
final class CsvReportExporter extends ReportExporter {

    CsvReportExporter(ZoneId zone) {
        super(zone);
    }

    @Override
    protected void begin(ReportTable report, StringBuilder out) {}

    @Override
    protected void header(List<ReportTable.Column> columns, StringBuilder out) {
        line(columns.stream().map(c -> quote(c.label())).toList(), out);
    }

    @Override
    protected void row(List<ReportTable.Column> columns, List<Object> cells, StringBuilder out) {
        line(
                java.util.stream.IntStream.range(0, cells.size())
                        .mapToObj(i -> columns.get(i).kind() == ReportTable.Kind.TEXT
                                ? quote(neutralise(render(cells.get(i))))
                                : quote(render(cells.get(i))))
                        .toList(),
                out);
    }

    @Override
    protected void end(ReportTable report, StringBuilder out) {}

    static String neutralise(String text) {
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            return "'" + text;
        }
        return text;
    }

    static String quote(String text) {
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    private static void line(List<String> fields, StringBuilder out) {
        out.append(String.join(",", fields)).append("\r\n");
    }
}
