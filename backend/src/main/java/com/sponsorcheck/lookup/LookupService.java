package com.sponsorcheck.lookup;

import com.sponsorcheck.lookup.CheckResponse.MatchType;
import com.sponsorcheck.lookup.CheckResponse.Outcome;
import com.sponsorcheck.lookup.CheckResponse.Route;
import com.sponsorcheck.lookup.CheckResponse.SponsorMatch;
import com.sponsorcheck.matching.NameNormaliser;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Looks a company name up on one country's register (DECISIONS.md D7, D21).
 *
 * <ol>
 *   <li>Normalise the name with the same {@link NameNormaliser} the import used.</li>
 *   <li>Exact match on the normalised name. If there is one, stop.</li>
 *   <li>Otherwise, trigram similarity in Postgres.</li>
 *   <li>Group rows into companies (D19) and decide MATCH, POSSIBLE_MATCHES or NO_MATCH.</li>
 * </ol>
 */
@Service
public class LookupService {

    /** Countries with a register loaded. */
    static final Set<String> SUPPORTED_COUNTRIES = Set.of("GB", "NL", "IE", "DK", "US", "CA");

    /** A similar name must score at least this to count as a confident match. */
    static final double MATCH_THRESHOLD = 0.6;

    /** If the runner-up is this close to the best, we can't tell them apart, so the user picks (D7 guardrail). */
    static final double AMBIGUITY_GAP = 0.05;

    /**
     * Words a company adds after its brand in its legal name (D32). Legal forms such as "Ltd" are
     * already removed by the normaliser. Kept short on purpose: a word like "Solutions" or "Care"
     * often names a different business, so it isn't here.
     */
    static final Set<String> BRAND_EXTRA_WORDS = Set.of(
            "bank", "group", "holdings", "holding", "uk", "gb", "britain", "europe", "emea", "international",
            "global", "services", "technology", "technologies", "tech", "digital", "london", "financial",
            // Dutch register (D35): "Booking.com Nederland B.V." is still Booking.com
            "nederland", "netherlands", "benelux",
            // Irish permit data (D37): "Stripe Payments Ireland Limited" style names
            "ireland", "eire",
            // Danish register (D38): "Oticon Denmark A/S"
            "denmark", "danmark", "nordic", "nordics", "scandinavia",
            // US H-1B filings (D39): "Siemens USA", "Bosch North America"
            "usa", "us", "america", "americas", "north",
            // Canadian LMIA data (D40): "Amazon Development Centre Canada ULC"
            "canada", "canadian");

    /** Most companies returned for POSSIBLE_MATCHES. More is noise in a popup. */
    static final int MAX_MATCHES = 5;

    private final RegisterQueries queries;

    public LookupService(RegisterQueries queries) {
        this.queries = queries;
    }

    public CheckResponse check(String country, String name) {
        String normalised = NameNormaliser.normalise(name);
        if (normalised.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name has no letters or digits");
        }
        if (!SUPPORTED_COUNTRIES.contains(country)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "country not supported yet: " + country);
        }
        LocalDate dataAsOf = queries.dataAsOf(country).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "register for " + country + " has not been imported yet"));

        // "Acme Holdings t/a Acme Foods" on a job post: try each name and keep the best result.
        CheckResponse best = null;
        for (String part : NameNormaliser.splitTradingAs(name)) {
            CheckResponse response = checkOne(country, name, NameNormaliser.normalise(part), dataAsOf);
            if (best == null || rank(response) > rank(best)) {
                best = response;
            }
        }
        return best;
    }

    private CheckResponse checkOne(String country, String query, String normalised, LocalDate dataAsOf) {
        List<CandidateRow> rows = queries.findExact(country, normalised);
        MatchType type = MatchType.EXACT;
        if (rows.isEmpty()) {
            rows = queries.findSimilar(country, normalised);
            type = MatchType.SIMILAR;
        }
        List<SponsorMatch> companies = groupByCompany(rows, type);
        if (type == MatchType.SIMILAR && decide(companies) != Outcome.MATCH) {
            List<SponsorMatch> brand = uniqueBrandMatch(normalised, companies);
            if (!brand.isEmpty()) {
                return new CheckResponse(country, query, Outcome.MATCH, dataAsOf, brand);
            }
        }
        return new CheckResponse(country, query, decide(companies), dataAsOf, trim(companies));
    }

    /**
     * D32: "Monzo" on a job post and "Monzo Bank Ltd" on the register score only 0.55 by trigrams,
     * because pg_trgm's score falls as the register name gets longer. But the register name is the
     * brand plus a generic word, which is how companies name their legal entities. If exactly one
     * company on the register has that shape, it is the employer. If two do ("Barclays Bank" and
     * "Barclays Bank UK"), we can't tell them apart, and the usual rules (D22) decide.
     */
    static List<SponsorMatch> uniqueBrandMatch(String normalisedQuery, List<SponsorMatch> companies) {
        if (normalisedQuery.length() < 3) {
            return List.of();   // "bt", "hp": too short to trust as a prefix
        }
        List<SponsorMatch> brandShaped = companies.stream()
                .filter(company -> isBrandPlusExtraWords(normalisedQuery, company.legalName()))
                .toList();
        // One legal name can be listed in several towns ("Monzo Bank Ltd", London and Cardiff), and
        // grouping (D21) makes those separate entries. UK company names are unique at Companies House,
        // so the same normalised legal name is one employer: count names, not entries.
        long distinctNames = brandShaped.stream().map(c -> NameNormaliser.normalise(c.legalName())).distinct().count();
        if (distinctNames != 1) {
            return List.of();
        }
        return brandShaped.stream()
                .map(c -> new SponsorMatch(c.legalName(), c.town(), MatchType.BRAND, c.score(), c.routes(), c.recentCount()))
                .toList();
    }

    /** True for ("monzo", "Monzo Bank Ltd") and ("acme", "Acme UK Holdings Limited"), false for ("acme", "Acme Foods Ltd"). */
    static boolean isBrandPlusExtraWords(String normalisedQuery, String legalName) {
        List<String> query = List.of(normalisedQuery.split(" "));
        for (String part : NameNormaliser.splitTradingAs(legalName)) {
            List<String> words = List.of(NameNormaliser.normalise(part).split(" "));
            if (words.size() > query.size()
                    && words.subList(0, query.size()).equals(query)
                    && BRAND_EXTRA_WORDS.containsAll(words.subList(query.size(), words.size()))) {
                return true;
            }
        }
        return false;
    }

    /** Several rows per company (one per route, D19) become one entry with a list of routes. */
    static List<SponsorMatch> groupByCompany(List<CandidateRow> rows, MatchType type) {
        Map<List<String>, List<CandidateRow>> byCompany = new LinkedHashMap<>();
        for (CandidateRow row : rows) {
            byCompany.computeIfAbsent(java.util.Arrays.asList(row.legalName(), row.town()), k -> new ArrayList<>())
                    .add(row);
        }
        return byCompany.values().stream()
                .map(group -> new SponsorMatch(
                        group.getFirst().legalName(),
                        group.getFirst().town(),
                        type,
                        round(group.stream().mapToDouble(CandidateRow::score).max().orElse(0)),
                        group.stream()
                                .filter(r -> r.route() != null)   // the Dutch register has no routes
                                .map(r -> new Route(r.route(), r.rating())).distinct().toList(),
                        group.getFirst().recentCount()))
                .sorted(Comparator.comparingDouble(SponsorMatch::score).reversed())
                .toList();
    }

    static Outcome decide(List<SponsorMatch> companies) {
        if (companies.isEmpty()) {
            return Outcome.NO_MATCH;
        }
        double top = companies.getFirst().score();
        boolean clearWinner = companies.size() == 1 || top - companies.get(1).score() > AMBIGUITY_GAP;
        return top >= MATCH_THRESHOLD && clearWinner ? Outcome.MATCH : Outcome.POSSIBLE_MATCHES;
    }

    private static List<SponsorMatch> trim(List<SponsorMatch> companies) {
        if (decide(companies) == Outcome.MATCH) {
            return List.of(companies.getFirst());
        }
        return companies.subList(0, Math.min(MAX_MATCHES, companies.size()));
    }

    /** Orders results for the "t/a" case: a clear match beats possible matches, which beat nothing. */
    private static double rank(CheckResponse response) {
        double topScore = response.matches().isEmpty() ? 0 : response.matches().getFirst().score();
        return (2 - response.outcome().ordinal()) + topScore;
    }

    private static double round(double score) {
        return Math.round(score * 100) / 100.0;
    }
}
