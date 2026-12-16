package com.sponsorcheck.ingest;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class HttpClientConfigTest {

    @Test
    void everyDownloadSaysWhoWeAre() {
        RestClient.Builder builder = RestClient.builder();
        new HttpClientConfig().userAgent("sponsorcheck/test").customize(builder);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://example.org/register"))
                .andExpect(header("User-Agent", "sponsorcheck/test"))
                .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));

        builder.build().get().uri("https://example.org/register").retrieve().body(String.class);

        server.verify();
    }
}
