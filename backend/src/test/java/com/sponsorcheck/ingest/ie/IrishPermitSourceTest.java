package com.sponsorcheck.ingest.ie;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** No network: statistics pages and spreadsheets are served by MockRestServiceServer. */
class IrishPermitSourceTest {

    static final String BASE = "https://enterprise.gov.ie";
    static final String FILE_2026 = BASE + "/en/publications/publication-files/employment-permits-issued-to-companies-2026.xlsx";
    static final String FILE_2025 = "https://www.enterprise.gov.ie/en/publications/publication-files/permits-issued-to-companies-2025.xlsx";
    static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    /** Links as the real pages have them: other spreadsheets too, absolute and relative hrefs. */
    static String page(String companiesHref) {
        return """
                <html><body><main>
                <a href="/en/publications/publication-files/employment-permits-by-nationality-2026.xlsx">By nationality</a>
                <a href="%s">Companies</a>
                <a href="/en/publications/publication-files/employment-permits-by-county-2026.xlsx">By county</a>
                </main></body></html>
                """.formatted(companiesHref);
    }

    private static Clock on(String date) {
        return Clock.fixed(Instant.parse(date + "T06:00:00Z"), ZoneOffset.UTC);
    }

    @Test
    void countsTheLast12PublishedMonthsAcrossTwoYearFiles() throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(BASE + "/en/publications/employment-permit-statistics-2026.html"))
                .andRespond(withSuccess(page("/en/publications/publication-files/employment-permits-issued-to-companies-2026.xlsx"), MediaType.TEXT_HTML));
        server.expect(requestTo(FILE_2026))
                .andRespond(withSuccess(PermitSheetParserTest.resource("companies-2026-sample.xlsx"), XLSX));
        server.expect(requestTo(BASE + "/en/publications/employment-permit-statistics-2025.html"))
                .andRespond(withSuccess(page(FILE_2025), MediaType.TEXT_HTML));
        server.expect(requestTo(FILE_2025))
                .andRespond(withSuccess(PermitSheetParserTest.resource("companies-2025-sample.xlsx"), XLSX));

        SourceSnapshot snapshot = new IrishPermitSource(builder, BASE, on("2026-12-07")).fetch();

        // January to November 2026 from the 2026 file, plus December 2025 from the 2025 file.
        assertThat(snapshot.dataAsOf()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(snapshot.sourceUrl()).isEqualTo(URI.create(FILE_2026));
        assertThat(permits(snapshot)).isEqualTo(Map.of(
                "Google Ireland Limited", 277 + 26,
                "Stripe Payments Europe Limited", 1,
                "12 Tables Eastside Limited", 1,
                "Acme Test Limited", 2));   // December 2025 only
        // "Zyntrica Technologies Limited" had its only permit in October 2025: outside the window, so not listed.
        server.verify();
    }

    @Test
    void earlyJanuaryUsesLastYearAloneUntilTheNewPageExists() throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(BASE + "/en/publications/employment-permit-statistics-2027.html"))
                .andRespond(withResourceNotFound());
        server.expect(requestTo(BASE + "/en/publications/employment-permit-statistics-2026.html"))
                .andRespond(withSuccess(page(FILE_2026), MediaType.TEXT_HTML));
        server.expect(requestTo(FILE_2026))
                .andRespond(withSuccess(PermitSheetParserTest.resource("companies-2026-sample.xlsx"), XLSX));

        SourceSnapshot snapshot = new IrishPermitSource(builder, BASE, on("2027-01-03")).fetch();

        assertThat(snapshot.dataAsOf()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(permits(snapshot)).containsEntry("Google Ireland Limited", 277);
        server.verify();
    }

    @Test
    void pageMustLinkExactlyOneCompaniesSpreadsheet() {
        assertThatThrownBy(() -> IrishPermitSource.findCompaniesFile("<a href='/x/by-county.xlsx'>x</a>", BASE + "/p.html"))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("found 0");
        assertThat(IrishPermitSource.findCompaniesFile(page("/f/employment-permits-issued-to-companies-2026.xlsx"), BASE + "/en/p.html"))
                .isEqualTo(URI.create(BASE + "/f/employment-permits-issued-to-companies-2026.xlsx"));
    }

    private static Map<String, Integer> permits(SourceSnapshot snapshot) {
        return snapshot.rows().stream().collect(Collectors.toMap(RegisterRow::legalName, RegisterRow::permitsIssued));
    }
}
