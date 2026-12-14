package com.sponsorcheck.ingest.us;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.us.LcaTestFiles.Case;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LcaFileParserTest {

    @TempDir
    File dir;

    private File write(byte[] bytes) throws IOException {
        File f = new File(dir, "LCA_Disclosure_Data_FY2026_Q4.xlsx");
        Files.write(f.toPath(), bytes);
        return f;
    }

    @Test
    void countsOnlyCertifiedH1bCasesPerEmployer() throws IOException {
        File f = write(LcaTestFiles.file(LcaTestFiles.HEADER, List.of(
                new Case("I-200-1", "Certified", "H-1B", "Google LLC", null),
                new Case("I-200-2", "Certified", "H-1B", "Google LLC", ""),
                new Case("I-200-3", "Denied", "H-1B", "Google LLC", null),
                new Case("I-200-4", "Certified - Withdrawn", "H-1B", "Google LLC", null),
                new Case("I-200-5", "Certified", "E-3 Australian", "Atlassian US, Inc.", null),
                new Case("I-200-6", "Certified", "H-1B", "Meta Platforms, Inc.", "Meta"),
                new Case("I-200-7", "Withdrawn", "H-1B", "Tiny Startup Inc", null))));
        LcaTally tally = new LcaTally();

        LcaFileParser.parse(f, tally);

        assertThat(tally.rowsRead()).isEqualTo(7);
        assertThat(tally.byEmployer()).containsExactly(
                java.util.Map.entry("Google LLC", 2),
                java.util.Map.entry("Meta Platforms, Inc. t/a Meta", 1));
    }

    @Test
    void aCaseInTwoFilesCountsOnce() throws IOException {
        byte[] bytes = LcaTestFiles.file(LcaTestFiles.HEADER,
                List.of(new Case("I-200-1", "Certified", "H-1B", "Google LLC", null)));
        LcaTally tally = new LcaTally();

        LcaFileParser.parse(write(bytes), tally);
        LcaFileParser.parse(write(bytes), tally);

        assertThat(tally.byEmployer()).containsEntry("Google LLC", 1);
    }

    @Test
    void extraOrReorderedColumnsAreFine() throws IOException {
        List<String> reordered = List.of("EMPLOYER_NAME", "SOMETHING_NEW", "VISA_CLASS", "TRADE_NAME_DBA",
                "CASE_STATUS", "CASE_NUMBER");
        LcaTally tally = new LcaTally();

        LcaFileParser.parse(write(LcaTestFiles.file(reordered,
                List.of(new Case("I-1", "Certified", "H-1B", "Stripe, Inc.", null)))), tally);

        assertThat(tally.byEmployer()).containsEntry("Stripe, Inc.", 1);
    }

    @Test
    void aRenamedColumnRejectsTheFile() throws IOException {
        List<String> renamed = LcaTestFiles.HEADER.stream()
                .map(h -> h.equals("EMPLOYER_NAME") ? "EMPLOYER_BUSINESS_NAME" : h).toList();

        File f = write(LcaTestFiles.file(renamed, List.of()));

        assertThatThrownBy(() -> LcaFileParser.parse(f, new LcaTally()))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("EMPLOYER_NAME");
    }

    @Test
    void aFileThatIsNotExcelIsRejected() throws IOException {
        File f = write("<html>Access denied</html>".getBytes());

        assertThatThrownBy(() -> LcaFileParser.parse(f, new LcaTally()))
                .isInstanceOf(SourceFormatException.class);
    }
}
