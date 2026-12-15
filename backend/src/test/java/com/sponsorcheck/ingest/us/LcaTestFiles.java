package com.sponsorcheck.ingest.us;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

/**
 * Builds small LCA files with the real column order (from DOL's FY2026 Q4 record layout, first
 * columns only). The real files are over 50 MB, too big to keep in the repository.
 */
final class LcaTestFiles {

    static final List<String> HEADER = List.of("CASE_NUMBER", "CASE_STATUS", "RECEIVED_DATE", "DECISION_DATE",
            "ORIGINAL_CERT_DATE", "VISA_CLASS", "JOB_TITLE", "SOC_CODE", "SOC_TITLE", "FULL_TIME_POSITION",
            "BEGIN_DATE", "END_DATE", "TOTAL_WORKER_POSITIONS", "NEW_EMPLOYMENT", "CONTINUED_EMPLOYMENT",
            "CHANGE_PREVIOUS_EMPLOYMENT", "NEW_CONCURRENT_EMPLOYMENT", "CHANGE_EMPLOYER", "AMENDED_PETITION",
            "EMPLOYER_NAME", "TRADE_NAME_DBA", "EMPLOYER_ADDRESS1", "EMPLOYER_CITY", "EMPLOYER_STATE");

    /** One row per case: case number, status, visa class, employer, trade name. */
    record Case(String number, String status, String visaClass, String employer, String tradeName) {
    }

    static byte[] file(List<String> header, List<Case> cases) throws IOException {
        try (SXSSFWorkbook wb = new SXSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("LCA_Disclosure_Data");
            var head = sheet.createRow(0);
            for (int c = 0; c < header.size(); c++) {
                head.createCell(c).setCellValue(header.get(c));
            }
            for (int r = 0; r < cases.size(); r++) {
                Case k = cases.get(r);
                var row = sheet.createRow(r + 1);
                set(row, header, "CASE_NUMBER", k.number());
                set(row, header, "CASE_STATUS", k.status());
                set(row, header, "VISA_CLASS", k.visaClass());
                set(row, header, "EMPLOYER_NAME", k.employer());
                set(row, header, "TRADE_NAME_DBA", k.tradeName());
                set(row, header, "JOB_TITLE", "Software Engineer");
                set(row, header, "EMPLOYER_STATE", "CA");
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static void set(org.apache.poi.ss.usermodel.Row row, List<String> header, String column, String value) {
        int i = header.indexOf(column);
        if (i >= 0 && value != null) {
            row.createCell(i).setCellValue(value);
        }
    }

    private LcaTestFiles() {
    }
}
