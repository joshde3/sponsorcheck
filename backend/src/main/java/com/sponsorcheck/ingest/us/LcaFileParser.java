package com.sponsorcheck.ingest.us;

import com.github.pjfanning.xlsx.SharedStringsImplementationType;
import com.github.pjfanning.xlsx.StreamingReader;
import com.sponsorcheck.ingest.SourceFormatException;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;

/**
 * Reads one DOL "LCA_Disclosure_Data_FY2026_Q4.xlsx" file into a {@link LcaTally} (D39).
 *
 * <p>Each file has well over 100,000 rows and nearly 100 columns, more than 50 MB zipped. Loading
 * it the normal way (one object per cell) would need gigabytes of heap. The streaming reader keeps
 * only a few rows in memory, and the shared-strings table (every distinct text in the file) goes
 * to a temporary file instead of the heap.
 *
 * <p>Only the columns we use are pinned, by name, so DOL can add or reorder columns freely, but
 * renaming one we read rejects the import.
 */
final class LcaFileParser {

    static final List<String> REQUIRED_COLUMNS =
            List.of("CASE_NUMBER", "CASE_STATUS", "VISA_CLASS", "EMPLOYER_NAME", "TRADE_NAME_DBA");

    private LcaFileParser() {
    }

    static void parse(File xlsx, LcaTally tally) {
        try (Workbook workbook = StreamingReader.builder()
                .rowCacheSize(200)          // rows held in memory at a time
                .bufferSize(64 * 1024)
                .setSharedStringsImplementationType(SharedStringsImplementationType.TEMP_FILE_BACKED)   // on disk, not the heap
                .open(xlsx)) {
            Iterator<Row> rows = workbook.getSheetAt(0).iterator();
            if (!rows.hasNext()) {
                throw new SourceFormatException("LCA file has no rows: " + xlsx.getName());
            }
            Map<String, Integer> column = header(rows.next());
            int caseNumber = column.get("CASE_NUMBER");
            int status = column.get("CASE_STATUS");
            int visaClass = column.get("VISA_CLASS");
            int employer = column.get("EMPLOYER_NAME");
            int tradeName = column.get("TRADE_NAME_DBA");
            while (rows.hasNext()) {
                Row row = rows.next();
                tally.add(text(row, caseNumber), text(row, status), text(row, visaClass),
                        text(row, employer), text(row, tradeName));
            }
        } catch (SourceFormatException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // The file is already on disk, so a failure here means it isn't a readable workbook.
            throw new SourceFormatException("Not a readable LCA Excel file " + xlsx.getName() + ": " + e);
        }
    }

    private static Map<String, Integer> header(Row row) {
        Map<String, Integer> column = new HashMap<>();
        for (Cell cell : row) {
            column.putIfAbsent(text(cell).toUpperCase(Locale.ROOT), cell.getColumnIndex());
        }
        List<String> missing = REQUIRED_COLUMNS.stream().filter(c -> !column.containsKey(c)).toList();
        if (!missing.isEmpty()) {
            throw new SourceFormatException("LCA file is missing columns " + missing);
        }
        return column;
    }

    private static String text(Row row, int index) {
        return text(row.getCell(index));
    }

    private static String text(Cell cell) {
        if (cell == null) {
            return "";
        }
        if (cell.getCellType() == CellType.STRING) {
            return cell.getStringCellValue().replace(' ', ' ').strip();
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            double v = cell.getNumericCellValue();
            return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
        }
        return "";
    }
}
