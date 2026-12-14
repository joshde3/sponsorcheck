package com.sponsorcheck.ingest.nl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sponsorcheck.ingest.SourceSnapshot;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** No network: the page is served from a trimmed copy of the real one. */
class IndSponsorRegisterSourceTest {

    @Test
    void downloadsThePageAndParsesIt() throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String url = "https://ind.nl" + IndSponsorRegisterSource.PAGE_PATH;
        server.expect(requestTo(url))
                .andRespond(withSuccess(IndRegisterParserTest.sample(), MediaType.TEXT_HTML));

        SourceSnapshot snapshot = new IndSponsorRegisterSource(builder, "https://ind.nl").fetch();

        assertThat(snapshot.sourceUrl()).isEqualTo(URI.create(url));
        assertThat(snapshot.dataAsOf()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(snapshot.rows()).hasSize(5);
        server.verify();
    }
}
