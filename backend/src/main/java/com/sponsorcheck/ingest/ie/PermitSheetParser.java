package com.sponsorcheck.ingest.ie;

import com.sponsorcheck.ingest.SourceFormatException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Reads one year's "employment permits issued to companies" spreadsheet (DECISIONS.md D37).
 *
 * <p>The layout changes from year to year: 2025 has month names ("January") under a blank first
 * heading and a "Grand Total" row at the top; 2026 has "Employer Name", "Permits Issued Jan" and a
 * "Total" row at the bottom. So instead of pinning one header, the parser looks for the heading row
 * by its month columns, and then checks everything strictly: months must run from January without
 * gaps, and every count must be a whole number.
 */
final class PermitSheetParser {

    private static final List<String> MONTHS = List.of("jan", "feb", "mar", "apr", "may", "jun",
            "jul", "aug", "sep", "oct", "nov", "dec");
    /** The heading row must be near the top; anything further down means the layout changed. */
    private static final int HEADER_SEARCH_ROWS = 10;

    private PermitSheetParser() {
    }

    /**
     * @param lastMonth   the last month with data, 1 = January. The file covers January to this month.
     * @param byEmployer  employer name as printed, to permits per month (index 0 = January)
     */
    record YearSheet(int lastMonth, Map<String, int[]> byEmployer) {
    }

    static YearSheet parse(byte[] xlsx) {
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(xlsx))) {
            if (workbook.getNumberOfSheets() != 1) {
                throw new SourceFormatException("Expected 1 sheet, found " + workbook.getNumberOfSheets());
            }
            return parse(workbook.getSheetAt(0));
        } catch (IOException e) {
            // The bytes are already in memory, so this isn't a network problem: POI couldn't read
            // them as a workbook (for example an HTML error page served instead of the file).
            throw new SourceFormatException("Not a readable Excel file: " + e.getMessage());
        } catch (RuntimeException e) {
            if (e instanceof SourceFormatException) {
                throw e;
            }
            // POI throws its own unchecked exceptions for files that aren't valid Excel.
            throw new SourceFormatException("Not a readable Excel file: " + e);
        }
    }

    private static YearSheet parse(Sheet sheet) {
        int headerRow = -1;
        Map<Integer, Integer> monthByColumn = Map.of();
        for (int r = sheet.getFirstRowNum(); r <= Math.min(sheet.getLastRowNum(), HEADER_SEARCH_ROWS); r++) {
            Map<Integer, Integer> found = monthColumns(sheet.getRow(r));
            if (!found.isEmpty()) {
                headerRow = r;
                monthByColumn = found;
                break;
            }
        }
        if (headerRow < 0) {
            throw new SourceFormatException("No heading row with month columns in the first " + HEADER_SEARCH_ROWS + " rows");
        }
        List<Integer> months = monthByColumn.values().stream().sorted().toList();
        for (int i = 0; i < months.size(); i++) {
            if (months.get(i) != i + 1) {
                throw new SourceFormatException("Month columns don't run from January without gaps: " + months);
            }
        }

        Map<String, int[]> byEmployer = new LinkedHashMap<>();
        for (int r = headerRow + 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            String name = row == null ? "" : text(row.getCell(0));
            if (name.isEmpty() || isTotal(name)) {
                continue;   // blank spacer rows and the "Total" / "Grand Total" line
            }
            int[] counts = byEmployer.computeIfAbsent(name, k -> new int[12]);
            for (Map.Entry<Integer, Integer> column : monthByColumn.entrySet()) {
                counts[column.getValue() - 1] += count(row.getCell(column.getKey()), name);
            }
        }
        return new YearSheet(months.size(), byEmployer);
    }

    /** Column index to month (1-12), for every heading cell that names a month. */
    private static Map<Integer, Integer> monthColumns(Row row) {
        Map<Integer, Integer> result = new TreeMap<>();
        if (row == null) {
            return result;
        }
        for (Cell cell : row) {
            String heading = text(cell).toLowerCase(Locale.ROOT);
            // "January", "Jan" or "Permits Issued Jan": the month is the last word.
            String[] words = heading.split("\\s+");
            String last = words[words.length - 1];
            for (int m = 0; m < 12; m++) {
                if (last.length() >= 3 && fullMonthName(m).startsWith(last) && last.startsWith(MONTHS.get(m))) {
                    result.put(cell.getColumnIndex(), m + 1);
                }
            }
        }
        return result;
    }

    private static String fullMonthName(int m) {
        return java.time.Month.of(m + 1).name().toLowerCase(Locale.ROOT);
    }

    private static boolean isTotal(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("total") || n.equals("grand total");
    }

    private static String text(Cell cell) {
        if (cell == null) {
            return "";
        }
        return cell.getCellType() == CellType.STRING ? cell.getStringCellValue().replace(' ', ' ').strip() : "";
    }

    /** An empty cell is 0. A number must be a whole number; anything else means the columns moved. */
    private static int count(Cell cell, String employer) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return 0;
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            double value = cell.getNumericCellValue();
            if (value >= 0 && value == Math.rint(value)) {
                return (int) value;
            }
        }
        if (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank()) {
            return 0;
        }
        throw new SourceFormatException("Permit count for " + employer + " is not a whole number: " + cell);
    }
}
