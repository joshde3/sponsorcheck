package com.sponsorcheck.lookup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sponsorcheck.TestcontainersConfig;
import com.sponsorcheck.ingest.RegisterImporter;
import com.sponsorcheck.lookup.CheckResponse.MatchType;
import com.sponsorcheck.lookup.CheckResponse.Outcome;
import com.sponsorcheck.lookup.CheckResponse.Route;
import com.sponsorcheck.lookup.CheckResponse.SponsorMatch;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Import(TestcontainersConfig.class)
class LookupServiceTest {

    @Autowired
    LookupService lookup;

    @Autowired
    RegisterImporter importer;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void loadRegister() {
        LookupTestData.clear(jdbc);
        LookupTestData.load(importer);
    }

    @AfterEach
    void cleanUp() {
        LookupTestData.clear(jdbc);   // the Spring context and database are shared with other test classes
    }

    @Test
    void exactNameGroupsAllRoutesOfOneCompany() {
        CheckResponse response = lookup.check("GB", "Monzo Bank");

        assertThat(response.outcome()).isEqualTo(Outcome.MATCH);
        assertThat(response.dataAsOf()).isEqualTo(LookupTestData.DATA_AS_OF);
        SponsorMatch match = response.matches().getFirst();
        assertThat(match.legalName()).isEqualTo("Monzo Bank Limited");
        assertThat(match.matchType()).isEqualTo(MatchType.EXACT);
        assertThat(match.score()).isEqualTo(1.0);
        assertThat(match.routes()).extracting(Route::route).containsExactly(
                "Global Business Mobility: Senior or Specialist Worker", "Skilled Worker");
    }

    @Test
    void legalSuffixAndPunctuationDoNotMatter() {
        CheckResponse response = lookup.check("GB", "MONZO BANK LTD.");

        assertThat(response.outcome()).isEqualTo(Outcome.MATCH);
        assertThat(response.matches().getFirst().matchType()).isEqualTo(MatchType.EXACT);
    }

    @Test
    void tradingNameFindsTheLegalCompany() {
        CheckResponse response = lookup.check("GB", "Acme Foods");

        assertThat(response.outcome()).isEqualTo(Outcome.MATCH);
        assertThat(response.matches().getFirst().legalName()).isEqualTo("Acme Holdings Ltd t/a Acme Foods");
    }

    @Test
    void typoIsASimilarMatch() {
        CheckResponse response = lookup.check("GB", "Deliveroo Hopp");

        assertThat(response.outcome()).isEqualTo(Outcome.MATCH);
        SponsorMatch match = response.matches().getFirst();
        assertThat(match.legalName()).isEqualTo("Deliveroo Hop Ltd");
        assertThat(match.matchType()).isEqualTo(MatchType.SIMILAR);
        assertThat(match.score()).isBetween(LookupService.MATCH_THRESHOLD, 0.99);
    }

    @Test
    void wordOrderDoesNotMatter() {
        CheckResponse response = lookup.check("GB", "Bank Monzo");

        assertThat(response.outcome()).isEqualTo(Outcome.MATCH);
        assertThat(response.matches().getFirst().score()).isEqualTo(1.0);   // pg_trgm builds trigrams per word
    }

    @Test
    void closeCandidatesAreReturnedForTheUserToPick() {
        CheckResponse response = lookup.check("GB", "Brightstar Carr");   // equally close to "care" and "cars"

        assertThat(response.outcome()).isEqualTo(Outcome.POSSIBLE_MATCHES);
        assertThat(response.matches()).extracting(SponsorMatch::legalName)
                .containsExactlyInAnyOrder("Brightstar Care Ltd", "Brightstar Cars Ltd");
    }

    @Test
    void clearlyBetterCandidateWins() {
        // "barclays bank" scores 0.75, "barclays bank uk" 0.6: the shorter name is the better guess.
        CheckResponse response = lookup.check("GB", "Barclays");

        assertThat(response.outcome()).isEqualTo(Outcome.MATCH);
        assertThat(response.matches()).extracting(SponsorMatch::legalName).containsExactly("Barclays Bank PLC");
    }

    @Test
    void brandNameMatchesTheOnlyCompanyNamedBrandPlusGenericWords() {
        // "monzo" vs "monzo bank" scores only 0.55, below MATCH_THRESHOLD. But "Monzo Bank Ltd" is the
        // brand plus "Bank", and no other company has that shape, so it is the employer (D32).
        CheckResponse response = lookup.check("GB", "monzo");

        assertThat(response.outcome()).isEqualTo(Outcome.MATCH);
        assertThat(response.matches()).singleElement().satisfies(match -> {
            assertThat(match.legalName()).isEqualTo("Monzo Bank Limited");
            assertThat(match.matchType()).isEqualTo(MatchType.BRAND);
        });
    }

    @Test
    void brandRuleDoesNotPickBetweenTwoBrandShapedCompanies() {
        // Two "Brightstar ..." companies, but "Care" and "Cars" aren't generic words, so the rule
        // doesn't apply and the user still picks.
        CheckResponse response = lookup.check("GB", "Brightstar");

        assertThat(response.outcome()).isEqualTo(Outcome.POSSIBLE_MATCHES);
    }

    @Test
    void sameNameInTwoTownsIsTwoCompanies() {
        CheckResponse response = lookup.check("GB", "Northern Care");

        assertThat(response.outcome()).isEqualTo(Outcome.POSSIBLE_MATCHES);
        assertThat(response.matches()).extracting(SponsorMatch::town).containsExactlyInAnyOrder("Leeds", "Hull");
    }

    @Test
    void unrelatedNameIsNoMatch() {
        CheckResponse response = lookup.check("GB", "Zebra Quantum Widgets");

        assertThat(response.outcome()).isEqualTo(Outcome.NO_MATCH);
        assertThat(response.matches()).isEmpty();
        assertThat(response.dataAsOf()).isEqualTo(LookupTestData.DATA_AS_OF);
    }

    @Test
    void postWithTradingAsUsesTheBetterName() {
        CheckResponse response = lookup.check("GB", "Some Unknown Group t/a Monzo");

        assertThat(response.matches()).extracting(SponsorMatch::legalName).contains("Monzo Bank Limited");
    }

    @Test
    void registerNotImportedIsUnavailable() {
        jdbc.sql("DELETE FROM register_entry").update();

        assertThatThrownBy(() -> lookup.check("GB", "Monzo"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503");
    }
}
