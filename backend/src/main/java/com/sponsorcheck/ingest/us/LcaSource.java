package com.sponsorcheck.ingest.us;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.RegisterSource;
import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * United States: employers with certified H-1B labour condition applications (LCAs) in the last
 * four published quarters, from the Department of Labor's disclosure files (DECISIONS.md D39).
 *
 * <p>An LCA is the first step of an H-1B: the employer must file one, and have it certified,
 * before it can petition USCIS. So a certified LCA shows the employer is sponsoring, though not
 * that USCIS approved the visa. USCIS's own employer files stopped after FY2023.
 */
@Component
public class LcaSource implements RegisterSource {

    static final String PAGE_PATH = "/agencies/eta/foreign-labor/performance";
    private static final Pattern FILE = Pattern.compile("(?i).*/LCA_Disclosure_Data_FY(\\d{4})_Q([1-4])\\.xlsx");
    private static final int QUARTERS = 4;
    private static final Logger log = LoggerFactory.getLogger(LcaSource.class);

    private final RestClient http;
    private final String baseUrl;

    public LcaSource(RestClient.Builder builder,
                     @Value("${sponsorcheck.us.base-url:https://www.dol.gov}") String baseUrl) {
        this.http = builder.baseUrl(baseUrl).build();
        this.baseUrl = baseUrl;
    }

    @Override
    public String country() {
        return "US";
    }

    @Override
    public int minimumRows() {
        return 10_000;   // tens of thousands of employers file H-1B LCAs each year
    }

    /** New files come out once a quarter and are large, so the daily run reads them once a week. */
    @Override
    public Duration minimumInterval() {
        return Duration.ofDays(7);
    }

    record QuarterFile(int fiscalYear, int quarter, URI url) {
        /** Last day of the quarter. The US fiscal year starts on 1 October, so FY2026 Q1 ends 31 Dec 2025. */
        LocalDate end() {
            return YearMonth.of(fiscalYear - 1, 12).plusMonths(3L * (quarter - 1)).atEndOfMonth();
        }
    }

    @Override
    public SourceSnapshot fetch() {
        String html = http.get().uri(PAGE_PATH).retrieve().body(String.class);
        List<QuarterFile> files = latestQuarters(html == null ? "" : html, baseUrl + PAGE_PATH);
        LcaTally tally = new LcaTally();
        for (QuarterFile file : files) {
            Path tmp = download(file.url());
            try {
                LcaFileParser.parse(tmp.toFile(), tally);
                log.info("Read {} ({} rows so far, {} employers)", file.url(), tally.rowsRead(), tally.byEmployer().size());
            } finally {
                deleteQuietly(tmp);
            }
        }
        List<RegisterRow> rows = new ArrayList<>();
        tally.byEmployer().forEach((name, count) -> rows.add(new RegisterRow(name, null, null, null, null, count)));
        return new SourceSnapshot(files.getFirst().url(), files.getFirst().end(), rows);
    }

    /** The newest four quarters linked from the page, newest first. Fewer than four means the page changed. */
    static List<QuarterFile> latestQuarters(String html, String pageUrl) {
        Map<String, QuarterFile> byQuarter = new LinkedHashMap<>();
        for (var a : Jsoup.parse(html, pageUrl).select("a[href]")) {
            String href = a.absUrl("href");
            Matcher m = FILE.matcher(href);
            if (m.matches()) {
                QuarterFile f = new QuarterFile(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), URI.create(href));
                byQuarter.putIfAbsent(f.fiscalYear() + "Q" + f.quarter(), f);
            }
        }
        List<QuarterFile> newest = byQuarter.values().stream()
                .sorted(Comparator.comparingInt((QuarterFile f) -> f.fiscalYear() * 10 + f.quarter()).reversed())
                .limit(QUARTERS)
                .toList();
        if (newest.size() < QUARTERS) {
            throw new SourceFormatException("Expected at least " + QUARTERS + " LCA disclosure files on " + pageUrl
                    + ", found " + newest.size());
        }
        // Four consecutive quarters, or the window isn't twelve months.
        for (int i = 1; i < newest.size(); i++) {
            if (!newest.get(i).end().plusMonths(3).withDayOfMonth(1)
                    .equals(newest.get(i - 1).end().withDayOfMonth(1))) {
                throw new SourceFormatException("LCA files are not four consecutive quarters: " + newest);
            }
        }
        return newest;
    }

    /** Streams the file to a temporary file, so it is never held in memory whole. */
    private Path download(URI url) {
        try {
            Path tmp = Files.createTempFile("lca-", ".xlsx");
            http.get().uri(url).exchange((request, response) -> {
                if (!response.getStatusCode().is2xxSuccessful()) {
                    throw new IllegalStateException("HTTP " + response.getStatusCode() + " for " + url);
                }
                Files.copy(response.getBody(), tmp, StandardCopyOption.REPLACE_EXISTING);
                return null;
            });
            return tmp;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Could not delete {}", file, e);
        }
    }
}
