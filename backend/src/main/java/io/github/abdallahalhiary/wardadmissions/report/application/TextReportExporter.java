package io.github.abdallahalhiary.wardadmissions.report.application;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** A plain-text table for printing or pasting into an email: title, period, aligned columns, notes. */
final class TextReportExporter extends ReportExporter {

    private final List<List<String>> lines = new ArrayList<>();

    TextReportExporter(ZoneId zone) {
        super(zone);
    }

    @Override
    protected void begin(ReportTable report, StringBuilder out) {
        lines.clear();
        out.append(oneLine(report.title())).append('\n');
        out.append("Period: ").append(period(report)).append('\n');
        out.append("Generated: ")
                .append(render(report.generatedAt()))
                .append(" (")
                .append(zone())
                .append(")\n\n");
    }

    @Override
    protected void header(List<ReportTable.Column> columns, StringBuilder out) {
        lines.add(columns.stream().map(c -> oneLine(c.label())).toList());
    }

    @Override
    protected void row(List<ReportTable.Column> columns, List<Object> cells, StringBuilder out) {
        lines.add(cells.stream().map(c -> oneLine(render(c))).toList());
    }

    @Override
    protected void end(ReportTable report, StringBuilder out) {
        int columns = report.columns().size();
        int[] width = new int[columns];
        for (List<String> line : lines) {
            for (int i = 0; i < columns; i++) {
                width[i] = Math.max(width[i], line.get(i).length());
            }
        }
        for (int l = 0; l < lines.size(); l++) {
            List<String> line = lines.get(l);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < columns; i++) {
                boolean number = l > 0 && report.columns().get(i).kind() != ReportTable.Kind.TEXT;
                String cell = line.get(i);
                String padding = " ".repeat(width[i] - cell.length());
                text.append(i == 0 ? "" : "  ").append(number ? padding + cell : cell + padding);
            }
            out.append(text.toString().stripTrailing()).append('\n');
            if (l == 0) {
                int total = java.util.Arrays.stream(width).sum() + 2 * (columns - 1);
                out.append("-".repeat(total)).append('\n');
            }
        }
        if (report.rows().isEmpty()) {
            out.append("(no data for this period)\n");
        }
        out.append('\n');
        report.notes().forEach(n -> out.append("Note: ").append(oneLine(n)).append('\n'));
    }

    /** Control characters (line breaks included) would break the layout; they become spaces. */
    private static String oneLine(String text) {
        return text.codePoints()
                .map(c -> Character.isISOControl(c) ? ' ' : c)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }
}
