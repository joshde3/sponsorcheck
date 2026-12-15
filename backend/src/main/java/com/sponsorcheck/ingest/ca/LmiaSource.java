package com.sponsorcheck.ingest.ca;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.RegisterSource;
import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.net.URI;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Canada: employers that got a positive Labour Market Impact Assessment (LMIA) in the last four
 * published quarters, from ESDC's open data (DECISIONS.md D40).
 *
 * <p>Canada has no sponsor licence. Most employers who hire a foreign worker need a positive LMIA
 * first, which says no Canadian was available for the job. ESDC publishes the employers each
 * quarter as one spreadsheet. We read the list of files from the Open Government Portal's CKAN
 * API (JSON) instead of scraping its HTML page, and add up the approved positions per employer.
 */
@Component
public class LmiaSource implements RegisterSource {

    static final String DATASET_ID = "90fed587-1364-4f33-a9ee-208181dc0b97";
    static final String PACKAGE_PATH = "/data/api/action/package_show?id=" + DATASET_ID;
    /** English files, by calendar quarter, e.g. tfwp_2026q2_pos_en.xlsx. The French ones end _fr. */
    private static final Pattern FILE = Pattern.compile("(?i).*/tfwp_(\\d{4})q([1-4])_pos_en\\.xlsx");
    private static final int QUARTERS = 4;

    private final RestClient http;

    public LmiaSource(RestClient.Builder builder,
                      @Value("${sponsorcheck.ca.base-url:https://open.canada.ca}") String baseUrl) {
        this.http = builder.baseUrl(baseUrl).build();
    }

    @Override
    public String country() {
        return "CA";
    }

    @Override
    public int minimumRows() {
        return 8_000;   // about 20,000 employers in four quarters; one quarter alone has 6,500-10,000
    }

    record QuarterFile(int year, int quarter, URI url) {
        LocalDate end() {
            return YearMonth.of(year, quarter * 3).atEndOfMonth();
        }

        int index() {
            return year * 4 + quarter - 1;
        }
    }

    @Override
    public SourceSnapshot fetch() {
        Package dataset = http.get().uri(PACKAGE_PATH).retrieve().body(Package.class);
        List<QuarterFile> files = latestQuarters(dataset);
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (QuarterFile file : files) {
            // The download URL answers with a redirect to Azure blob storage; the HTTP client
            // follows it (Spring Boot's default for RestClient.Builder is to follow redirects).
            byte[] xlsx = http.get().uri(file.url()).retrieve().body(byte[].class);
            LmiaFileParser.parse(xlsx == null ? new byte[0] : xlsx).forEach((name, n) -> totals.merge(name, n, Integer::sum));
        }
        List<RegisterRow> rows = new ArrayList<>();
        totals.forEach((name, positions) -> rows.add(new RegisterRow(name, null, null, null, null, positions)));
        return new SourceSnapshot(files.getFirst().url(), files.getFirst().end(), rows);
    }

    /** The newest four consecutive quarters in the dataset, newest first. */
    static List<QuarterFile> latestQuarters(Package dataset) {
        if (dataset == null || !dataset.success() || dataset.result() == null || dataset.result().resources() == null) {
            throw new SourceFormatException("CKAN package_show for " + DATASET_ID + " returned no resources");
        }
        Map<Integer, QuarterFile> byQuarter = new LinkedHashMap<>();
        for (Resource resource : dataset.result().resources()) {
            Matcher m = resource.url() == null ? null : FILE.matcher(resource.url());
            if (m != null && m.matches()) {
                QuarterFile f = new QuarterFile(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), URI.create(resource.url()));
                byQuarter.putIfAbsent(f.index(), f);
            }
        }
        List<QuarterFile> newest = byQuarter.values().stream()
                .sorted(Comparator.comparingInt(QuarterFile::index).reversed())
                .limit(QUARTERS)
                .toList();
        if (newest.size() < QUARTERS) {
            throw new SourceFormatException("Expected at least " + QUARTERS + " quarterly LMIA files, found " + newest.size());
        }
        for (int i = 1; i < newest.size(); i++) {
            if (newest.get(i).index() != newest.get(i - 1).index() - 1) {
                throw new SourceFormatException("LMIA files are not four consecutive quarters: " + newest);
            }
        }
        return newest;
    }

    // The small part of the CKAN package_show JSON we read. Everything else is ignored.

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Package(boolean success, Result result) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Result(List<Resource> resources) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Resource(String url) {
    }
}
