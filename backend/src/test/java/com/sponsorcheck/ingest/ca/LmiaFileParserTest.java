package com.sponsorcheck.ingest.ca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sponsorcheck.ingest.SourceFormatException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Samples are trimmed copies of the real ESDC files: same title, headings and notes, a few employers. */
class LmiaFileParserTest {

    static byte[] resource(String name) throws IOException {
        try (var in = LmiaFileParserTest.class.getResourceAsStream("/ca/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void addsUpApprovedPositionsPerEmployerAcrossStreamsAndOccupations() throws IOException {
        // Sheet "positive": title row, heading row, padded province and stream cells, notes at the bottom.
        Map<String, Integer> positions = LmiaFileParser.parse(resource("tfwp-2026q2-sample.xlsx"));

        assertThat(positions).containsExactlyInAnyOrderEntriesOf(Map.of(
                "91521 Newfoundland & Labrador Inc.", 4,
                "DOF Subsea Canada Corp.", 1,
                "Shopify Inc.", 2,
                "Amazon Development Centre Canada ULC", 19,
                "10503070", 1));   // a numeric cell in the real file; kept as the text Excel shows
    }

    @Test
    void readsTheQuarterWhoseSheetIsCalledSheet1() throws IOException {
        Map<String, Integer> positions = LmiaFileParser.parse(resource("tfwp-2025q3-sample.xlsx"));

        assertThat(positions).hasSize(5).containsEntry("Amazon Development Centre Canada ULC", 33)
                .doesNotContainKey("Notes:");
    }

    @Test
    void rejectsAFileWithoutAnEmployerHeading() {
        byte[] xlsx = workbook(sheet -> {
            row(sheet, 0, "Province/Territory", "Company", "Approved Positions");
            row(sheet, 1, "Ontario", "Acme Inc.", 1);
        });

        assertThatThrownBy(() -> LmiaFileParser.parse(xlsx))
                .isInstanceOf(SourceFormatException.class).hasMessageContaining("Employer");
    }

    @Test
    void rejectsAPositionCountThatIsNotAWholeNumber() {
        byte[] xlsx = workbook(sheet -> {
            row(sheet, 0, "Employer", "Approved LMIAs", "Approved Positions");
            row(sheet, 1, "Acme Inc.", 1, "two");
        });

        assertThatThrownBy(() -> LmiaFileParser.parse(xlsx))
                .isInstanceOf(SourceFormatException.class).hasMessageContaining("Acme Inc.");
    }

    @Test
    void rejectsAnHtmlPageServedInsteadOfTheFile() {
        byte[] html = "<html><body>Service unavailable</body></html>".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> LmiaFileParser.parse(html)).isInstanceOf(SourceFormatException.class);
    }

    private static byte[] workbook(java.util.function.Consumer<Sheet> fill) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            fill.accept(wb.createSheet("positive"));
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void row(Sheet sheet, int index, Object... values) {
        Row row = sheet.createRow(index);
        for (int c = 0; c < values.length; c++) {
            if (values[c] instanceof Number n) {
                row.createCell(c).setCellValue(n.doubleValue());
            } else {
                row.createCell(c).setCellValue((String) values[c]);
            }
        }
    }
}
