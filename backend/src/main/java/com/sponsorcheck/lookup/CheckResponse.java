package com.sponsorcheck.lookup;

import java.time.LocalDate;
import java.util.List;

/**
 * The answer to "is this employer on the sponsor register?".
 *
 * @param outcome  MATCH: one clear company. POSSIBLE_MATCHES: several close names, or only weak ones,
 *                 so the user has to pick. NO_MATCH: nothing similar on the register.
 * @param dataAsOf when the register was published, so the user can judge how fresh the answer is (D4)
 */
public record CheckResponse(String country, String query, Outcome outcome, LocalDate dataAsOf,
                            List<SponsorMatch> matches) {

    public enum Outcome { MATCH, POSSIBLE_MATCHES, NO_MATCH }

    /**
     * EXACT: same normalised name. SIMILAR: close by trigram score.
     * BRAND: the register name is the job post's name plus only generic words such as "Bank" or "Group"
     * ("Monzo" and "Monzo Bank Ltd"), and no other company on the register fits that pattern (D32).
     */
    public enum MatchType { EXACT, SIMILAR, BRAND }

    /**
     * One company: its register lines grouped by legal name and town, with every route it may sponsor on.
     * recentCount: a count over the 12 months up to dataAsOf, for data that counts rather than lists.
     * IE: employment permits issued (D37). US: certified H-1B labour condition applications (D39).
     * Null for the licence registers (GB, NL, DK).
     */
    public record SponsorMatch(String legalName, String town, MatchType matchType, double score,
                               List<Route> routes, Integer recentCount) {
    }

    public record Route(String route, String rating) {
    }
}
