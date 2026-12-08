package io.github.abdallahalhiary.wardadmissions.report.application;

import java.io.StringWriter;
import java.time.ZoneId;
import java.util.List;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * XML written with the JDK's streaming writer, which escapes markup characters itself; characters that XML 1.0 cannot
 * hold at all are dropped first. Structure:
 *
 * <pre>{@code
 * <report name="occupancy" title="..." from="..." to="..." generatedAt="...">
 *   <columns><column key="ward" label="Ward" type="TEXT"/>...</columns>
 *   <rows><row><cell key="ward">MED</cell>...</row>...</rows>
 *   <notes><note>...</note></notes>
 * </report>
 * }</pre>
 */
final class XmlReportExporter extends ReportExporter {

    private StringWriter buffer;
    private XMLStreamWriter xml;

    XmlReportExporter(ZoneId zone) {
        super(zone);
    }

    @Override
    protected void begin(ReportTable report, StringBuilder out) {
        buffer = new StringWriter();
        try {
            xml = XMLOutputFactory.newFactory().createXMLStreamWriter(buffer);
            xml.writeStartDocument("UTF-8", "1.0");
            xml.writeStartElement("report");
            xml.writeAttribute("name", clean(report.name()));
            xml.writeAttribute("title", clean(report.title()));
            if (report.from() != null) {
                xml.writeAttribute("from", report.from().toString());
                xml.writeAttribute("to", report.to().toString());
            }
            xml.writeAttribute("generatedAt", report.generatedAt().toString());
            xml.writeAttribute("timeZone", zone().getId());
        } catch (XMLStreamException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    protected void header(List<ReportTable.Column> columns, StringBuilder out) {
        try {
            xml.writeStartElement("columns");
            for (ReportTable.Column c : columns) {
                xml.writeEmptyElement("column");
                xml.writeAttribute("key", c.key());
                xml.writeAttribute("label", clean(c.label()));
                xml.writeAttribute("type", c.kind().name());
            }
            xml.writeEndElement();
            xml.writeStartElement("rows");
        } catch (XMLStreamException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    protected void row(List<ReportTable.Column> columns, List<Object> cells, StringBuilder out) {
        try {
            xml.writeStartElement("row");
            for (int i = 0; i < cells.size(); i++) {
                xml.writeStartElement("cell");
                xml.writeAttribute("key", columns.get(i).key());
                if (cells.get(i) == null) {
                    xml.writeAttribute("empty", "true");
                } else {
                    xml.writeCharacters(clean(render(cells.get(i))));
                }
                xml.writeEndElement();
            }
            xml.writeEndElement();
        } catch (XMLStreamException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    protected void end(ReportTable report, StringBuilder out) {
        try {
            xml.writeEndElement(); // rows
            xml.writeStartElement("notes");
            for (String note : report.notes()) {
                xml.writeStartElement("note");
                xml.writeCharacters(clean(note));
                xml.writeEndElement();
            }
            xml.writeEndElement();
            xml.writeEndElement(); // report
            xml.writeEndDocument();
            xml.close();
        } catch (XMLStreamException e) {
            throw new IllegalStateException(e);
        }
        out.append(buffer);
    }

    /** Keeps only characters XML 1.0 allows: tab, newline, carriage return, and U+0020 upwards except surrogates. */
    static String clean(String text) {
        StringBuilder kept = new StringBuilder(text.length());
        text.codePoints()
                .filter(c -> c == 0x9
                        || c == 0xA
                        || c == 0xD
                        || (c >= 0x20 && c <= 0xD7FF)
                        || (c >= 0xE000 && c <= 0xFFFD)
                        || (c >= 0x10000 && c <= 0x10FFFF))
                .forEach(kept::appendCodePoint);
        return kept.toString();
    }
}
