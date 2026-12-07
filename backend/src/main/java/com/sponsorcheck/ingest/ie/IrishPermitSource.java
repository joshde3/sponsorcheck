package com.sponsorcheck.ingest.ie;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.RegisterSource;
import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Ireland: employment permits issued per company, from DETE's monthly statistics (DECISIONS.md D37).
 *
 * <p>Ireland has no sponsor licence, so this is not a register of sponsors. It says which employers
 * got employment permits recently. We count the last 12 published months: this year's file from
 * January to its latest month, plus the rest from last year's file. A fixed 12-month window keeps
 * the row count steady, so the 20% drop check (D4) doesn't fire every January when a new,
 * nearly empty year file starts.
 *
 * <p>The file names change between years ("permits-issued-to-companies-2025.xlsx",
 * "employment-permits-issued-to-companies-2026.xlsx"), so we find the link on each year's
 * statistics page instead of guessing it.
 */
@Component
public class IrishPermitSource implements RegisterSource {

    static final String PAGE_PATH = "/en/publications/employment-permit-statistics-%d.html";

    private final RestClient http;
    private final String baseUrl;
    private final Clock clock;

    @Autowired
    public IrishPermitSource(RestClient.Builder builder,
                             @Value("${sponsorcheck.ie.base-url:https://enterprise.gov.ie}") String baseUrl) {
        this(builder, baseUrl, Clock.systemUTC());
    }

    IrishPermitSource(RestClient.Builder builder, String baseUrl, Clock clock) {
        this.http = builder.baseUrl(baseUrl).build();
        this.baseUrl = baseUrl;
        this.clock = clock;
    }

    @Override
    public String country() {
        return "IE";
    }

    @Override
    public int minimumRows() {
        return 3_000;   // 9,635 employers had permits in the 12 months to November 2026
    }

    @Override
    public SourceSnapshot fetch() {
        int year = LocalDate.now(clock).getYear();
        // In early January this year's page may not exist yet: then the window is all of last year.
        Optional<YearFile> current = yearFile(year);
        YearFile previous = yearFile(year - 1)
                .orElseThrow(() -> new SourceFormatException("No permit statistics page for " + (year - 1)));

        int currentMonths = current.map(f -> f.sheet().lastMonth()).orElse(0);
        Map<String, Integer> totals = new LinkedHashMap<>();
        current.ifPresent(f -> add(totals, f.sheet(), 1, currentMonths));
        add(totals, previous.sheet(), currentMonths + 1, previous.sheet().lastMonth());

        List<RegisterRow> rows = new ArrayList<>();
        totals.forEach((name, permits) -> {
            if (permits > 0) {
                rows.add(new RegisterRow(name, null, null, null, null, permits));
            }
        });
        LocalDate asOf = currentMonths > 0
                ? YearMonth.of(year, currentMonths).atEndOfMonth()
                : YearMonth.of(year - 1, previous.sheet().lastMonth()).atEndOfMonth();
        return new SourceSnapshot(current.orElse(previous).url(), asOf, rows);
    }

    /** Adds months from..to (1-based, inclusive) of one year's sheet to the running totals. */
    private static void add(Map<String, Integer> totals, PermitSheetParser.YearSheet sheet, int from, int to) {
        sheet.byEmployer().forEach((name, months) -> {
            int sum = 0;
            for (int m = from; m <= to; m++) {
                sum += months[m - 1];
            }
            totals.merge(name, sum, Integer::sum);
        });
    }

    record YearFile(URI url, PermitSheetParser.YearSheet sheet) {
    }

    /** The year's spreadsheet, or empty if DETE hasn't published a page for that year yet. */
    Optional<YearFile> yearFile(int year) {
        String path = PAGE_PATH.formatted(year);
        String html;
        try {
            html = http.get().uri(path).retrieve().body(String.class);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
        URI fileUrl = findCompaniesFile(html == null ? "" : html, baseUrl + path);
        byte[] xlsx = http.get().uri(fileUrl).retrieve().body(byte[].class);
        return Optional.of(new YearFile(fileUrl, PermitSheetParser.parse(xlsx == null ? new byte[0] : xlsx)));
    }

    /** Exactly one distinct link to an "...issued-to-companies...xlsx" file must be on the page. */
    static URI findCompaniesFile(String html, String pageUrl) {
        Document doc = Jsoup.parse(html, pageUrl);
        List<String> links = doc.select("a[href]").stream()
                .map(a -> a.absUrl("href"))
                .filter(href -> href.toLowerCase().matches(".*issued-to-companies.*\\.xlsx"))
                .distinct()
                .toList();
        if (links.size() != 1) {
            throw new SourceFormatException("Expected 1 companies spreadsheet link on " + pageUrl + ", found " + links.size());
        }
        return URI.create(links.getFirst());
    }
}
