package com.sponsorcheck.ingest.dk;

import com.sponsorcheck.ingest.RegisterSource;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Denmark: companies certified by SIRI for the Fast-track Scheme (DECISIONS.md D38).
 * Published only as a web page with one table.
 */
@Component
public class SiriCertifiedSource implements RegisterSource {

    static final String PAGE_PATH = "/en-GB/Words-and-concepts/SIRI/Certified-companies";

    private final RestClient http;
    private final URI pageUrl;

    public SiriCertifiedSource(RestClient.Builder builder,
                               @Value("${sponsorcheck.dk.base-url:https://nyidanmark.dk}") String baseUrl) {
        this.http = builder.baseUrl(baseUrl).build();
        this.pageUrl = URI.create(baseUrl + PAGE_PATH);
    }

    @Override
    public String country() {
        return "DK";
    }

    @Override
    public int minimumRows() {
        return 400;   // the real page had 991 in October 2026
    }

    @Override
    public SourceSnapshot fetch() {
        String html = http.get().uri(PAGE_PATH).retrieve().body(String.class);
        SiriCertifiedParser.Parsed parsed = SiriCertifiedParser.parse(html == null ? "" : html);
        return new SourceSnapshot(pageUrl, parsed.lastUpdated(), parsed.rows());
    }
}
