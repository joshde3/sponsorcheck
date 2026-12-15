package com.sponsorcheck.ingest.ca;

import com.sponsorcheck.ingest.SourceFormatException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Reads one quarter's "employers who were issued a positive LMIA" spreadsheet (DECISIONS.md D40).
 *
 * <p>The real files have a title in the first row, the headings in the second, one row per
 * employer, stream and occupation, and numbered notes at the bottom with text only in the first
 * column. The sheet is named "positive" in some quarters and "Sheet1" in others, so we take the
 * only sheet and find the heading row by its column names. Columns are picked by name, not
 * position, and the notes are skipped because their employer cell is empty.
 */
final class LmiaFileParser {

    static final String EMPLOYER = "employer";
    static final String POSITIONS = "approved positions";
    /** The heading row must be near the top; anything further down means the layout changed. */
    private static final int HEADER_SEARCH_ROWS = 10;
    /** Shows numeric cells as Excel does, so an employer named 10503070 stays "10503070". */
    private static final DataFormatter FORMATTER = new DataFormatter(Locale.ROOT);

    private LmiaFileParser() {
    }

    /** Employer name as printed (spaces trimmed) to approved positions in this quarter. */
    static Map<String, Integer> parse(byte[] xlsx) {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(xlsx))) {
            if (workbook.getNumberOfSheets() != 1) {
                throw new SourceFormatException("Expected 1 sheet, found " + workbook.getNumberOfSheets());
            }
            return parse(workbook.getSheetAt(0));
        } catch (IOException e) {
            // The bytes are in memory, so this is POI failing to read them as a workbook
            // (for example an HTML error page served instead of the file), not a network problem.
            throw new SourceFormatException("Not a readable Excel file: " + e.getMessage());
        } catch (RuntimeException e) {
            if (e instanceof SourceFormatException) {
                throw e;
            }
            throw new SourceFormatException("Not a readable Excel file: " + e);
        }
    }

    private static Map<String, Integer> parse(Sheet sheet) {
        int headerRow = -1;
        int employerColumn = -1;
        int positionsColumn = -1;
        for (int r = sheet.getFirstRowNum(); r <= Math.min(sheet.getLastRowNum(), HEADER_SEARCH_ROWS); r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            List<String> headings = new ArrayList<>();
            for (int c = 0; c < row.getLastCellNum(); c++) {
                headings.add(text(row.getCell(c)).toLowerCase(Locale.ROOT));
            }
            if (headings.contains(EMPLOYER)) {
                headerRow = r;
                employerColumn = headings.indexOf(EMPLOYER);
                positionsColumn = headings.indexOf(POSITIONS);
                break;
            }
        }
        if (headerRow < 0) {
            throw new SourceFormatException("No heading row with an \"Employer\" column in the first " + HEADER_SEARCH_ROWS + " rows");
        }
        if (positionsColumn < 0) {
            throw new SourceFormatException("No \"Approved Positions\" column next to \"Employer\"");
        }

        Map<String, Integer> byEmployer = new LinkedHashMap<>();
        for (int r = headerRow + 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            String name = row == null ? "" : text(row.getCell(employerColumn));
            if (name.isEmpty()) {
                continue;   // blank rows and the notes at the bottom
            }
            byEmployer.merge(name, count(row.getCell(positionsColumn), name), Integer::sum);
        }
        return byEmployer;
    }

    private static String text(Cell cell) {
        if (cell == null) {
            return "";
        }
        // The files pad some cells with spaces and the odd no-break space.
        return FORMATTER.formatCellValue(cell).replace(' ', ' ').strip();
    }

    /** Approved positions must be a whole number of at least 1: a positive LMIA approves at least one. */
    private static int count(Cell cell, String employer) {
        if (cell != null && cell.getCellType() == CellType.NUMERIC) {
            double value = cell.getNumericCellValue();
            if (value >= 1 && value == Math.rint(value)) {
                return (int) value;
            }
        }
        throw new SourceFormatException("Approved positions for " + employer + " is not a whole number: " + cell);
    }
}
