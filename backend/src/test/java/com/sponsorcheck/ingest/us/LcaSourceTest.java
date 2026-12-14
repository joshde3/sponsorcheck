package com.sponsorcheck.ingest.us;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.SourceSnapshot;
import com.sponsorcheck.ingest.us.LcaTestFiles.Case;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** No network: the DOL page and files are served by MockRestServiceServer. */
class LcaSourceTest {

    static final String BASE = "https://www.dol.gov";

    /** Links as on the real page: the newest under /media/, older ones under /sites/.../pdfs/. */
    static final String PAGE = """
            <html><body>
            <a href="/media/LCA_Disclosure_Data_FY2026_Q1.xlsx">FY2026 Q1</a>
            <a href="/media/LCA_Disclosure_Data_FY2026_Q2.xlsx">FY2026 Q2</a>
            <a href="/media/LCA_Disclosure_Data_FY2026_Q3.xlsx">FY2026 Q3</a>
            <a href="/media/LCA_Disclosure_Data_FY2026_Q4.xlsx">FY2026 Q4</a>
            <a href="/media/LCA_Worksites_FY2026_Q4.xlsx">Worksites</a>
            <a href="/sites/dolgov/files/ETA/oflc/pdfs/LCA_Disclosure_Data_FY2025_Q4.xlsx">FY2025 Q4</a>
            <a href="/sites/dolgov/files/ETA/oflc/pdfs/LCA_Disclosure_Data_FY2025_Q3.xlsx">FY2025 Q3</a>
            <a href="/sites/dolgov/files/ETA/oflc/pdfs/PERM_Disclosure_Data_FY2026_Q4.xlsx">PERM</a>
            </body></html>
            """;

    @Test
    void picksTheNewestFourQuartersInOrder() {
        List<LcaSource.QuarterFile> files = LcaSource.latestQuarters(PAGE, BASE + LcaSource.PAGE_PATH);

        assertThat(files).extracting(f -> f.fiscalYear() + "Q" + f.quarter())
                .containsExactly("2026Q4", "2026Q3", "2026Q2", "2026Q1");
        assertThat(files.getFirst().url()).isEqualTo(URI.create(BASE + "/media/LCA_Disclosure_Data_FY2026_Q4.xlsx"));
    }

    @Test
    void quarterEndsFollowTheUsFiscalYear() {
        assertThat(new LcaSource.QuarterFile(2026, 1, null).end()).isEqualTo(LocalDate.of(2025, 12, 31));
        assertThat(new LcaSource.QuarterFile(2026, 2, null).end()).isEqualTo(LocalDate.of(2026, 3, 31));
        assertThat(new LcaSource.QuarterFile(2026, 4, null).end()).isEqualTo(LocalDate.of(2026, 9, 30));
    }

    @Test
    void rejectsAPageWithAGapInTheQuarters() {
        String gap = PAGE.replace("<a href=\"/media/LCA_Disclosure_Data_FY2026_Q2.xlsx\">FY2026 Q2</a>", "");

        assertThatThrownBy(() -> LcaSource.latestQuarters(gap, BASE + LcaSource.PAGE_PATH))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("consecutive");
    }

    @Test
    void rejectsAPageWithTooFewFiles() {
        assertThatThrownBy(() -> LcaSource.latestQuarters("<a href='/media/LCA_Disclosure_Data_FY2026_Q4.xlsx'>x</a>", BASE))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("found 1");
    }

    @Test
    void downloadsFourFilesAndCountsEachEmployerOnce() throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        MediaType xlsx = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        server.expect(requestTo(BASE + LcaSource.PAGE_PATH)).andRespond(withSuccess(PAGE, MediaType.TEXT_HTML));
        for (int q = 4; q >= 1; q--) {
            byte[] file = LcaTestFiles.file(LcaTestFiles.HEADER, List.of(
                    new Case("I-" + q + "-1", "Certified", "H-1B", "Google LLC", null),
                    new Case("I-" + q + "-2", q == 4 ? "Certified" : "Denied", "H-1B", "Stripe, Inc.", null)));
            server.expect(requestTo(BASE + "/media/LCA_Disclosure_Data_FY2026_Q" + q + ".xlsx"))
                    .andRespond(withSuccess(file, xlsx));
        }

        SourceSnapshot snapshot = new LcaSource(builder, BASE).fetch();

        assertThat(snapshot.dataAsOf()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(snapshot.rows().stream().collect(Collectors.toMap(RegisterRow::legalName, RegisterRow::recentCount)))
                .containsExactlyInAnyOrderEntriesOf(java.util.Map.of("Google LLC", 4, "Stripe, Inc.", 1));
        server.verify();
    }
}
