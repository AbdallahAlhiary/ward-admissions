package io.github.abdallahalhiary.wardadmissions.report.web;

import io.github.abdallahalhiary.wardadmissions.platform.security.StaffPrincipal;
import io.github.abdallahalhiary.wardadmissions.report.application.ReportExporter;
import io.github.abdallahalhiary.wardadmissions.report.application.ReportService;
import io.github.abdallahalhiary.wardadmissions.report.application.ReportTable;
import io.github.abdallahalhiary.wardadmissions.shared.domain.ValidationException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Reports as JSON (for the app) or as a download: {@code format=csv}, {@code text} or {@code xml}. Report names:
 * occupancy, admissions, length-of-stay, procedures, outstanding-procedures, utilization. Periods are hospital dates,
 * {@code from} and {@code to} both included; the default is the last 30 days.
 */
@RestController
class ReportController {

    private final ReportService reports;
    private final Clock clock;

    ReportController(ReportService reports, Clock clock) {
        this.reports = reports;
        this.clock = clock;
    }

    @GetMapping("/api/v1/reports/{name}")
    ResponseEntity<?> report(
            @AuthenticationPrincipal StaffPrincipal me,
            @PathVariable String name,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            @RequestParam(defaultValue = "json") String format) {
        ReportTable table = reports.run(me.id(), ReportService.Name.parse(name), from, to);
        if (format.equalsIgnoreCase("json")) {
            return ResponseEntity.ok(ReportResponse.of(table));
        }
        ReportExporter.Format chosen;
        try {
            chosen = ReportExporter.Format.valueOf(format.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ValidationException.of("format", "must be json, csv, text or xml");
        }
        byte[] file = ReportExporter.of(chosen, clock.getZone()).export(table);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(chosen.mediaType + ";charset=UTF-8"))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(ReportExporter.fileName(table, chosen, clock.getZone()))
                                .build()
                                .toString())
                .body(file);
    }

    record ColumnView(String key, String label, String type) {}

    record ReportResponse(
            String name,
            String title,
            @Nullable LocalDate from,
            @Nullable LocalDate to,
            Instant generatedAt,
            List<ColumnView> columns,
            List<Map<String, Object>> rows,
            List<String> notes) {

        static ReportResponse of(ReportTable t) {
            return new ReportResponse(
                    t.name(),
                    t.title(),
                    t.from(),
                    t.to(),
                    t.generatedAt(),
                    t.columns().stream()
                            .map(c ->
                                    new ColumnView(c.key(), c.label(), c.kind().name()))
                            .toList(),
                    t.rows().stream()
                            .map(row -> {
                                Map<String, Object> cells = new LinkedHashMap<>();
                                for (int i = 0; i < row.size(); i++) {
                                    cells.put(t.columns().get(i).key(), row.get(i));
                                }
                                return cells;
                            })
                            .toList(),
                    t.notes());
        }
    }
}
