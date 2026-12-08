package ru.foodmanager.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class ShoppingExport {
    private static final String TITLE = "Список покупок";
    private static final String CONFLICT = "Некоторые блюда конфликтуют с текущими ограничениями. Проверьте рацион перед покупкой.";
    private static final ClassPathResource FONT = new ClassPathResource("fonts/DejaVuSans.ttf");
    private static final float PDF_MARGIN = 48;
    private static final float PDF_FONT_SIZE = 11;
    private static final float PDF_LINE_HEIGHT = 17;

    public static String grams(BigDecimal value) {
        return number(value, 0) + " г";
    }

    public static String rubles(BigDecimal value) {
        return number(value, 2) + " ₽";
    }

    private static String number(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    public byte[] export(PlanningService.Shopping shopping, Format format) throws IOException {
        var lines = new ArrayList<String>();
        lines.add(TITLE);
        if (shopping.hasConflicts()) lines.add(CONFLICT);
        lines.add("");
        shopping.items().forEach(item -> lines.add(item.name() + " · " + grams(item.grams()) + " · " + rubles(item.cost())));
        lines.add("");
        lines.add("Итого: " + rubles(shopping.totalCost()));
        return switch (format) {
            case TXT -> ("\uFEFF" + String.join("\r\n", lines) + "\r\n").getBytes(StandardCharsets.UTF_8);
            case DOCX -> docx(lines);
            case PDF -> pdf(lines);
        };
    }

    private static byte[] docx(List<String> lines) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            writeEntry(zip, "[Content_Types].xml", """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                      <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                      <Override PartName="/word/document.xml"
                        ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                    </Types>
                    """);
            writeEntry(zip, "_rels/.rels", """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="word/document.xml"
                        Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument"/>
                    </Relationships>
                    """);
            var document = new StringBuilder("""
                    <?xml version="1.0" encoding="UTF-8"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
                    """);
            for (var line : lines) {
                var text = line.codePoints().filter(c -> c == 9 || c == 10 || c == 13
                                || (c >= 32 && c <= 0xD7FF) || (c >= 0xE000 && c <= 0xFFFD) || c >= 0x10000)
                        .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                        .toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
                document.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(text).append("</w:t></w:r></w:p>");
            }
            writeEntry(zip, "word/document.xml", document.append("</w:body></w:document>").toString());
        }
        return bytes.toByteArray();
    }

    private static void writeEntry(ZipOutputStream zip, String name, String value) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(value.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static byte[] pdf(List<String> lines) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var document = new PDDocument(); var fontData = FONT.getInputStream()) {
            document.getDocumentInformation().setTitle(TITLE);
            var font = PDType0Font.load(document, fontData);
            var pageSize = PDRectangle.A4;
            var wrapped = new ArrayList<String>();
            for (var line : lines) {
                wrapPdfLine(line, font, pageSize.getWidth() - 2 * PDF_MARGIN, wrapped);
            }
            int pageLines = (int) ((pageSize.getHeight() - 2 * PDF_MARGIN) / PDF_LINE_HEIGHT);
            for (int start = 0; start < wrapped.size(); start += pageLines) {
                var page = new PDPage(pageSize);
                document.addPage(page);
                try (var stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(font, PDF_FONT_SIZE);
                    stream.setLeading(PDF_LINE_HEIGHT);
                    stream.newLineAtOffset(PDF_MARGIN, pageSize.getHeight() - PDF_MARGIN);
                    for (var line : wrapped.subList(start, Math.min(start + pageLines, wrapped.size()))) {
                        stream.showText(line);
                        stream.newLine();
                    }
                    stream.endText();
                }
            }
            document.save(bytes);
        }
        return bytes.toByteArray();
    }

    private static void wrapPdfLine(String line, PDType0Font font, float maxWidth, List<String> output) throws IOException {
        var current = new StringBuilder();
        float width = 0;
        for (int offset = 0; offset < line.length();) {
            int codePoint = line.codePointAt(offset);
            offset += Character.charCount(codePoint);
            var glyph = Character.isWhitespace(codePoint) ? " " : Character.toString(codePoint);
            float glyphWidth;
            try {
                glyphWidth = font.getStringWidth(glyph);
            } catch (IllegalArgumentException missingGlyph) {
                glyph = "�";
                glyphWidth = font.getStringWidth(glyph);
            }
            glyphWidth *= PDF_FONT_SIZE / 1000;
            if (width + glyphWidth > maxWidth) {
                int wordBreak = current.lastIndexOf(" ");
                if (wordBreak > 0) {
                    output.add(current.substring(0, wordBreak));
                    current.delete(0, wordBreak + 1);
                    width = font.getStringWidth(current.toString()) * PDF_FONT_SIZE / 1000;
                } else {
                    output.add(current.toString());
                    current.setLength(0);
                    width = 0;
                }
            }
            current.append(glyph);
            width += glyphWidth;
        }
        output.add(current.toString());
    }

    public enum Format {
        TXT("text/plain;charset=UTF-8"), DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        PDF("application/pdf");

        private final MediaType mediaType;

        Format(String mediaType) {
            this.mediaType = MediaType.parseMediaType(mediaType);
        }

        public MediaType mediaType() {
            return mediaType;
        }
    }
}
