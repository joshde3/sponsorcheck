package com.sponsorcheck.ingest.dk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class SiriCertifiedParserTest {

    static String sample() throws IOException {
        try (var in = SiriCertifiedParserTest.class.getResourceAsStream("/dk/certified-companies-sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsEveryCompanyWithItsCvrNumberAndTheDate() throws IOException {
        SiriCertifiedParser.Parsed parsed = SiriCertifiedParser.parse(sample());

        assertThat(parsed.lastUpdated()).isEqualTo(LocalDate.of(2026, 10, 21));
        assertThat(parsed.rows()).extracting(RegisterRow::legalName).containsExactly(
                "&TRADITION A/S", "3Shape A/S", "A.T. Kearney P/S", "Oticon Denmark A/S", "Aarhus Universitet");
        assertThat(parsed.rows().get(1).sourceRef()).isEqualTo("25553489");   // &nbsp; removed
        assertThat(parsed.rows().get(3).sourceRef()).isEqualTo("423380281");  // the real list's 9-digit typo is kept
    }

    @Test
    void rejectsRenamedHeadings() throws IOException {
        String renamed = sample().replace(">CVR no.<", ">CVR number<");

        assertThatThrownBy(() -> SiriCertifiedParser.parse(renamed))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("found 0");
    }

    @Test
    void rejectsAPageWithoutTheDate() throws IOException {
        String noDate = sample().replace("Last updated 21-10-2026", "Published by SIRI");

        assertThatThrownBy(() -> SiriCertifiedParser.parse(noDate))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("Last updated");
    }

    @Test
    void rejectsTextInTheCvrColumn() throws IOException {
        String broken = sample().replace(">37811319<", ">Copenhagen<");

        assertThatThrownBy(() -> SiriCertifiedParser.parse(broken))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("Kearney");
    }

    @Test
    void sourceDownloadsThePageAndParsesIt() throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://nyidanmark.dk" + SiriCertifiedSource.PAGE_PATH))
                .andRespond(withSuccess(sample(), MediaType.TEXT_HTML));

        SourceSnapshot snapshot = new SiriCertifiedSource(builder, "https://nyidanmark.dk").fetch();

        assertThat(snapshot.dataAsOf()).isEqualTo(LocalDate.of(2026, 10, 21));
        assertThat(snapshot.rows()).hasSize(5);
        server.verify();
    }
}
