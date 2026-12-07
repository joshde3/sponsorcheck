package com.sponsorcheck.ingest.nl;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.SourceFormatException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * Parses the IND "Public register Work" page (DECISIONS.md D35).
 *
 * <p>The page is one HTML table: the organisation name in a {@code <th scope="row">} and the KvK
 * (Chamber of Commerce) number in a {@code <td>}. The date comes from the sentence
 * "The overview was last updated on 1 December 2026." Like the UK header check, anything
 * unexpected stops the import instead of loading half-right data.
 */
final class IndRegisterParser {

    /** Pinned column headings. If the IND renames them, the import is rejected and we get an alert. */
    static final List<String> EXPECTED_HEADER = List.of("Organisation", "KVK (Chamber of Commerce) number");

    private static final Pattern LAST_UPDATED =
            Pattern.compile("last updated on (\\d{1,2} [A-Za-z]+ \\d{4})");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
    /** KvK numbers are 8 digits, sometimes with leading zeros, so they stay strings. */
    private static final Pattern KVK = Pattern.compile("\\d{8}");

    private IndRegisterParser() {
    }

    record Parsed(LocalDate lastUpdated, List<RegisterRow> rows) {
    }

    static Parsed parse(String html) {
        Document doc = Jsoup.parse(html);
        Element table = findRegisterTable(doc);
        List<RegisterRow> rows = new ArrayList<>();
        for (Element tr : table.select("tbody > tr")) {
            Element nameCell = tr.selectFirst("th, td");
            Element kvkCell = tr.select("td").last();
            if (nameCell == null || kvkCell == null || nameCell == kvkCell) {
                throw new SourceFormatException("IND row without two cells: " + tr.text());
            }
            String name = clean(nameCell.text());
            String kvk = clean(kvkCell.text());
            if (name.isEmpty()) {
                continue;
            }
            // A few government bodies and foreign trade offices have no KvK number: the cell is empty.
            // Anything else that isn't 8 digits means the columns moved.
            if (!kvk.isEmpty() && !KVK.matcher(kvk).matches()) {
                throw new SourceFormatException("IND row has a KvK cell that isn't 8 digits: " + tr.text());
            }
            rows.add(new RegisterRow(name, null, null, null, kvk.isEmpty() ? null : kvk, null));
        }
        return new Parsed(lastUpdated(doc), rows);
    }

    /** String.strip() keeps non-breaking spaces (&amp;nbsp;), which the page uses for empty cells. */
    private static String clean(String text) {
        return text.replace('\u00a0', ' ').strip();
    }

    /** Exactly one table must have our two headings, so a page redesign can't make us read the wrong one. */
    private static Element findRegisterTable(Document doc) {
        List<Element> matching = doc.select("table").stream()
                .filter(t -> t.select("thead th").eachText().equals(EXPECTED_HEADER))
                .toList();
        if (matching.size() != 1) {
            throw new SourceFormatException("Expected 1 IND register table with header " + EXPECTED_HEADER
                    + ", found " + matching.size());
        }
        return matching.getFirst();
    }

    private static LocalDate lastUpdated(Document doc) {
        Matcher m = LAST_UPDATED.matcher(doc.body().text());
        if (!m.find()) {
            throw new SourceFormatException("IND page has no 'last updated on <date>' sentence");
        }
        try {
            return LocalDate.parse(m.group(1), DATE);
        } catch (DateTimeParseException e) {
            throw new SourceFormatException("IND date not understood: " + m.group(1));
        }
    }
}
