package com.sponsorcheck.ingest.nl;

import com.sponsorcheck.ingest.RegisterSource;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Netherlands: the IND public register of recognised sponsors for work and highly skilled
 * migrants (DECISIONS.md D35). There is no download, only a web page with one table, updated monthly.
 */
@Component
public class IndSponsorRegisterSource implements RegisterSource {

    static final String PAGE_PATH = "/en/public-register-recognised-sponsors/public-register-work";

    private final RestClient http;
    private final URI pageUrl;

    public IndSponsorRegisterSource(RestClient.Builder builder,
                                    @Value("${sponsorcheck.nl.base-url:https://ind.nl}") String baseUrl) {
        this.http = builder.baseUrl(baseUrl).build();
        this.pageUrl = URI.create(baseUrl + PAGE_PATH);
    }

    @Override
    public String country() {
        return "NL";
    }

    @Override
    public int minimumRows() {
        return 5_000;   // the real page had about 13,100 in December 2026
    }

    @Override
    public SourceSnapshot fetch() {
        String html = http.get().uri(PAGE_PATH).retrieve().body(String.class);
        IndRegisterParser.Parsed parsed = IndRegisterParser.parse(html == null ? "" : html);
        return new SourceSnapshot(pageUrl, parsed.lastUpdated(), parsed.rows());
    }
}
