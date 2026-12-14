package com.sponsorcheck.lookup;

import static org.assertj.core.api.Assertions.assertThat;

import com.sponsorcheck.lookup.CheckResponse.MatchType;
import com.sponsorcheck.lookup.CheckResponse.Route;
import com.sponsorcheck.lookup.CheckResponse.SponsorMatch;
import java.util.List;
import org.junit.jupiter.api.Test;

/** D32, without a database: which register names count as "the brand plus generic words". */
class BrandMatchTest {

    @Test
    void brandPlusGenericWordsQualifies() {
        assertThat(LookupService.isBrandPlusExtraWords("monzo", "Monzo Bank Ltd")).isTrue();
        assertThat(LookupService.isBrandPlusExtraWords("acme", "ACME UK Holdings Limited")).isTrue();
        assertThat(LookupService.isBrandPlusExtraWords("deliveroo", "Acme Ltd t/a Deliveroo Group")).isTrue();
        assertThat(LookupService.isBrandPlusExtraWords("adyen", "Adyen Nederland B.V.")).isTrue();   // Dutch register
        assertThat(LookupService.isBrandPlusExtraWords("oticon", "Oticon Denmark A/S")).isTrue();     // Danish register
        assertThat(LookupService.isBrandPlusExtraWords("bosch", "Bosch North America Corp")).isTrue(); // US filings
    }

    @Test
    void otherWordsOrTheSameNameDoNotQualify() {
        assertThat(LookupService.isBrandPlusExtraWords("acme", "Acme Foods Ltd")).isFalse();      // "foods" isn't generic
        assertThat(LookupService.isBrandPlusExtraWords("monzo", "Monzo Ltd")).isFalse();          // same name: the exact tier handles it
        assertThat(LookupService.isBrandPlusExtraWords("monzo", "Monq Ltd")).isFalse();
        assertThat(LookupService.isBrandPlusExtraWords("bank", "Bank of Monzo Ltd")).isFalse();   // must be a prefix
    }

    @Test
    void onlyAUniqueBrandShapedCompanyIsChosen() {
        SponsorMatch monzo = company("Monzo Bank Ltd", 0.55);
        SponsorMatch monq = company("Monq Ltd", 0.4);
        assertThat(LookupService.uniqueBrandMatch("monzo", List.of(monzo, monq)))
                .singleElement()
                .satisfies(m -> {
                    assertThat(m.legalName()).isEqualTo("Monzo Bank Ltd");
                    assertThat(m.matchType()).isEqualTo(MatchType.BRAND);
                });

        // Two Barclays entities fit, so the rule stays out of it.
        assertThat(LookupService.uniqueBrandMatch("barclays",
                List.of(company("Barclays Bank PLC", 0.75), company("Barclays Bank UK PLC", 0.6)))).isEmpty();
        // Too short to trust as a prefix.
        assertThat(LookupService.uniqueBrandMatch("bt", List.of(company("BT Group PLC", 0.4)))).isEmpty();
    }

    @Test
    void oneLegalNameListedInTwoTownsIsStillOneEmployer() {
        // The real register can list "Monzo Bank Ltd" in London and in Cardiff. Grouping by town (D21)
        // makes them two entries, but it is one legal name, so it is still a brand match, with both towns.
        List<SponsorMatch> result = LookupService.uniqueBrandMatch("monzo", List.of(
                company("Monzo Bank Ltd", "London", 0.55), company("MONZO BANK LIMITED", "Cardiff", 0.55),
                company("Monro Limited", "Coalville", 0.33)));

        assertThat(result).extracting(SponsorMatch::town).containsExactly("London", "Cardiff");
        assertThat(result).allSatisfy(m -> assertThat(m.matchType()).isEqualTo(MatchType.BRAND));
    }

    @Test
    void dutchRowsWithoutRoutesGiveAnEmptyRouteList() {
        // The IND register (D35) has no routes or ratings, so the popup must not show "null: null".
        List<SponsorMatch> grouped = LookupService.groupByCompany(List.of(
                new CandidateRow("Booking.com B.V.", null, null, null, null, java.time.LocalDate.of(2026, 12, 1), 1.0)),
                MatchType.EXACT);

        assertThat(grouped).singleElement().satisfies(m -> {
            assertThat(m.town()).isNull();
            assertThat(m.routes()).isEmpty();
        });
    }

    private static SponsorMatch company(String name, double score) {
        return company(name, "London", score);
    }

    private static SponsorMatch company(String name, String town, double score) {
        return new SponsorMatch(name, town, MatchType.SIMILAR, score, List.of(new Route("Skilled Worker", "Worker (A rating)")), null);
    }
}
