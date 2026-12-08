package io.github.abdallahalhiary.wardadmissions.report.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.abdallahalhiary.wardadmissions.report.application.ReportTable.Column;
import io.github.abdallahalhiary.wardadmissions.report.application.ReportTable.Kind;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The three file formats, fed text that is hostile to each of them. Ward and procedure names are typed by
 * administrators, so anything an administrator can type must come out as data, never as a formula, markup or a broken
 * row.
 */
class ReportExportersTest {

    private static final ZoneId AMMAN = ZoneId.of("Asia/Amman");
    private static final String FORMULA = "=HYPERLINK(\"http://example.invalid\",\"click\")";
    private static final String MESSY = "Ward \"B\", east\nwing <b>&amp;</b>\u0001 end";

    private final ReportTable report = new ReportTable(
            "occupancy",
            "Current bed occupancy",
            null,
            null,
            Instant.parse("2026-03-01T21:30:00Z"), // 00:30 on 2 March in Amman
            List.of(
                    new Column("ward", "Ward", Kind.TEXT),
                    new Column("beds", "Beds", Kind.INTEGER),
                    new Column("rate", "Occupancy %", Kind.DECIMAL),
                    new Column("due", "Earliest due", Kind.TIMESTAMP)),
            List.of(
                    row(FORMULA, 4L, new BigDecimal("66.7"), Instant.parse("2026-03-01T10:00:00Z")),
                    row(MESSY, 12L, null, null),
                    row("-1+2", 3L, new BigDecimal("-0.5"), null)),
            List.of("Occupancy % = occupied / beds in service x 100."));

    @Test
    void csvKeepsEveryCellInItsColumnAndDisarmsFormulas() {
        String csv = export(ReportExporter.Format.CSV);
        List<List<String>> parsed = parseCsv(csv);

        assertThat(csv).endsWith("\r\n");
        assertThat(parsed).hasSize(4).allSatisfy(r -> assertThat(r).hasSize(4));
        assertThat(parsed.get(0)).containsExactly("Ward", "Beds", "Occupancy %", "Earliest due");
        assertThat(parsed.get(1)).containsExactly("'" + FORMULA, "4", "66.7", "2026-03-01 13:00");
        assertThat(parsed.get(2)).containsExactly(MESSY, "12", "", "");
        // A text cell starting with '-' is disarmed; a negative number stays a number.
        assertThat(parsed.get(3)).containsExactly("'-1+2", "3", "-0.5", "");
    }

    @Test
    void xmlIsWellFormedAndRoundTripsTheText() throws Exception {
        String xml = export(ReportExporter.Format.XML);
        Document doc = DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        Element root = doc.getDocumentElement();
        assertThat(root.getTagName()).isEqualTo("report");
        assertThat(root.getAttribute("timeZone")).isEqualTo("Asia/Amman");
        NodeList rows = doc.getElementsByTagName("row");
        assertThat(rows.getLength()).isEqualTo(3);
        Element messy = (Element) rows.item(1);
        NodeList cells = messy.getElementsByTagName("cell");
        // Markup comes back as the same characters; the control character XML cannot hold is dropped.
        assertThat(cells.item(0).getTextContent()).isEqualTo(MESSY.replace("\u0001", ""));
        assertThat(((Element) cells.item(2)).getAttribute("empty")).isEqualTo("true");
        assertThat(xml).doesNotContain("<b>");
        assertThat(doc.getElementsByTagName("note").item(0).getTextContent()).startsWith("Occupancy %");
    }

    @Test
    void textIsAlignedAndOneLinePerRow() {
        String text = export(ReportExporter.Format.TEXT);
        List<String> lines = Arrays.asList(text.split("\n", -1));

        assertThat(lines.get(0)).isEqualTo("Current bed occupancy");
        assertThat(lines.get(1)).isEqualTo("Period: as at 2026-03-02 00:30");
        int header = lines.indexOf(
                lines.stream().filter(l -> l.startsWith("Ward")).findFirst().orElseThrow());
        List<String> table = lines.subList(header, header + 5);
        assertThat(table.get(1)).matches("-+");
        // Numbers are right-aligned: the Beds column ends at the same place on every row.
        int bedsEnd = table.get(0).indexOf("Beds") + "Beds".length();
        assertThat(table.get(2).charAt(bedsEnd - 1)).isEqualTo('4');
        assertThat(table.get(3).substring(bedsEnd - 2, bedsEnd)).isEqualTo("12");
        assertThat(table.get(3)).doesNotContain("\u0001").contains("east wing");
        assertThat(text).contains("Note: Occupancy % = occupied / beds in service x 100.");
    }

    @Test
    void snapshotFilesAreNamedAfterTheHospitalDate() {
        assertThat(ReportExporter.fileName(report, ReportExporter.Format.CSV, AMMAN))
                .isEqualTo("occupancy_2026-03-02.csv");
        ReportTable period = new ReportTable(
                "admissions",
                "Admissions",
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2026, 2, 28),
                Instant.parse("2026-03-01T21:30:00Z"),
                report.columns(),
                List.of(),
                List.of());
        assertThat(ReportExporter.fileName(period, ReportExporter.Format.XML, AMMAN))
                .isEqualTo("admissions_2026-02-01_2026-02-28.xml");
        assertThat(new String(
                        ReportExporter.of(ReportExporter.Format.TEXT, AMMAN).export(period), StandardCharsets.UTF_8))
                .contains("(no data for this period)");
    }

    private String export(ReportExporter.Format format) {
        return new String(ReportExporter.of(format, AMMAN).export(report), StandardCharsets.UTF_8);
    }

    private static List<Object> row(Object... cells) {
        return new ArrayList<>(Arrays.asList(cells));
    }

    /** A strict RFC 4180 reader, enough to check the writer. */
    static List<List<String>> parseCsv(String csv) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < csv.length(); i++) {
            char c = csv.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < csv.length() && csv.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\r' && i + 1 < csv.length() && csv.charAt(i + 1) == '\n') {
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
                i++;
            } else {
                cell.append(c);
            }
        }
        return rows;
    }
}
