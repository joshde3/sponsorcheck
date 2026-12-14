package com.sponsorcheck.ingest.dk;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.SourceFormatException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Parses SIRI's "Certified companies" page: the Danish Fast-track Scheme list (DECISIONS.md D38).
 *
 * <p>One HTML table, pasted from Excel: no {@code <thead>}, the headings are the first row's cells.
 * The date is in the page byline, "Last updated 21-10-2026". Same rules as the Dutch page (D35):
 * the headings are pinned and anything unexpected rejects the import.
 */
final class SiriCertifiedParser {

    static final List<String> EXPECTED_HEADER = List.of("Name of company", "CVR no.");

    private static final Pattern LAST_UPDATED = Pattern.compile("Last updated (\\d{2}-\\d{2}-\\d{4})");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    /**
     * CVR numbers are 8 digits, but the real list has typos (a 9-digit and a 7-digit one in
     * October 2026). The number is only shown, never matched on, so any short run of digits is kept.
     */
    private static final Pattern CVR = Pattern.compile("\\d{6,10}");

    private SiriCertifiedParser() {
    }

    record Parsed(LocalDate lastUpdated, List<RegisterRow> rows) {
    }

    static Parsed parse(String html) {
        Document doc = Jsoup.parse(html);
        Element table = findTable(doc);
        List<Element> trs = table.select("tr");
        List<RegisterRow> rows = new ArrayList<>();
        for (Element tr : trs.subList(1, trs.size())) {
            List<String> cells = cells(tr);
            if (cells.size() != 2) {
                throw new SourceFormatException("SIRI row without 2 cells: " + tr.text());
            }
            String name = cells.get(0);
            String cvr = cells.get(1).replace(" ", "");
            if (name.isEmpty()) {
                continue;
            }
            if (!cvr.isEmpty() && !CVR.matcher(cvr).matches()) {
                throw new SourceFormatException("SIRI row has a CVR cell that isn't a number: " + tr.text());
            }
            rows.add(new RegisterRow(name, null, null, null, cvr.isEmpty() ? null : cvr, null));
        }
        return new Parsed(lastUpdated(doc), rows);
    }

    /** Exactly one table whose first row is our two headings. */
    private static Element findTable(Document doc) {
        List<Element> matching = doc.select("table").stream()
                .filter(t -> {
                    Element first = t.selectFirst("tr");
                    return first != null && cells(first).equals(EXPECTED_HEADER);
                })
                .toList();
        if (matching.size() != 1) {
            throw new SourceFormatException("Expected 1 SIRI table with header " + EXPECTED_HEADER
                    + ", found " + matching.size());
        }
        return matching.getFirst();
    }

    private static List<String> cells(Element tr) {
        return tr.select("> td, > th").eachText().stream().map(SiriCertifiedParser::clean).toList();
    }

    /** The page uses &amp;nbsp; inside cells ("3Shape A/S&amp;nbsp;"), which String.strip() keeps. */
    private static String clean(String text) {
        return text.replace(' ', ' ').strip();
    }

    private static LocalDate lastUpdated(Document doc) {
        Matcher m = LAST_UPDATED.matcher(doc.body().text());
        if (!m.find()) {
            throw new SourceFormatException("SIRI page has no 'Last updated dd-mm-yyyy' line");
        }
        try {
            return LocalDate.parse(m.group(1), DATE);
        } catch (DateTimeParseException e) {
            throw new SourceFormatException("SIRI date not understood: " + m.group(1));
        }
    }
}
