package com.sponsorcheck.ingest.ie;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sponsorcheck.ingest.SourceFormatException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Samples are trimmed copies of the real DETE files: same headings and layout, a few employers. */
class PermitSheetParserTest {

    static byte[] resource(String name) throws IOException {
        try (var in = PermitSheetParserTest.class.getResourceAsStream("/ie/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void readsThe2026Layout() throws IOException {
        // "Employer Name", "Permits Issued Jan" ... "Permits Issued Nov", "Total"; total row at the bottom
        PermitSheetParser.YearSheet sheet = PermitSheetParser.parse(resource("companies-2026-sample.xlsx"));

        assertThat(sheet.lastMonth()).isEqualTo(11);
        assertThat(sheet.byEmployer()).containsOnlyKeys(
                "12 Tables Eastside Limited", "Google Ireland Limited", "Stripe Payments Europe Limited");
        assertThat(sheet.byEmployer().get("Google Ireland Limited"))
                .containsExactly(37, 19, 18, 16, 35, 33, 40, 41, 15, 16, 7, 0);
    }

    @Test
    void readsThe2025Layout() throws IOException {
        // Blank first heading, "January" ... "December", "Grand Total" row at the top, a blank spacer row
        PermitSheetParser.YearSheet sheet = PermitSheetParser.parse(resource("companies-2025-sample.xlsx"));

        assertThat(sheet.lastMonth()).isEqualTo(12);
        assertThat(sheet.byEmployer()).hasSize(4).doesNotContainKey("Grand Total");
        assertThat(sheet.byEmployer().get("Acme Test Limited")[11]).isEqualTo(2);
    }

    @Test
    void rejectsASheetWithoutMonthHeadings() throws IOException {
        byte[] noMonths = workbook(new String[][] {{"Employer", "Permits"}, {"Acme Limited", "3"}});

        assertThatThrownBy(() -> PermitSheetParser.parse(noMonths))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("month columns");
    }

    @Test
    void rejectsMonthsWithAGap() throws IOException {
        byte[] gap = workbook(new String[][] {{"Employer Name", "Permits Issued Jan", "Permits Issued Mar"}});

        assertThatThrownBy(() -> PermitSheetParser.parse(gap))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("without gaps");
    }

    @Test
    void rejectsTextWhereACountShouldBe() throws IOException {
        byte[] text = workbook(new String[][] {{"Employer Name", "Permits Issued Jan"}, {"Acme Limited", "Dublin"}});

        assertThatThrownBy(() -> PermitSheetParser.parse(text))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("Acme Limited");
    }

    @Test
    void rejectsAFileThatIsNotExcel() {
        assertThatThrownBy(() -> PermitSheetParser.parse("<html>Not found</html>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(SourceFormatException.class);
    }

    /** A one-sheet workbook with string cells, for layouts the real files don't have. */
    private static byte[] workbook(String[][] cells) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet();
            for (int r = 0; r < cells.length; r++) {
                var row = sheet.createRow(r);
                for (int c = 0; c < cells[r].length; c++) {
                    row.createCell(c).setCellValue(cells[r][c]);
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }
}
