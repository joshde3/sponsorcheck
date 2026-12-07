package com.sponsorcheck.ingest.nl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.SourceFormatException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class IndRegisterParserTest {

    static String sample() throws IOException {
        try (var in = IndRegisterParserTest.class.getResourceAsStream("/nl/public-register-work-sample.html")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void readsEveryOrganisationWithItsKvkNumberAndTheDate() throws IOException {
        IndRegisterParser.Parsed parsed = IndRegisterParser.parse(sample());

        assertThat(parsed.lastUpdated()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(parsed.rows()).hasSize(5);
        assertThat(parsed.rows().get(2)).isEqualTo(new RegisterRow("Booking.com B.V.", null, null, null, "31047344", null));
        assertThat(parsed.rows().get(1).sourceRef()).isEqualTo("02076358");            // leading zero kept
        assertThat(parsed.rows().get(3).legalName()).isEqualTo("ZTE Coöperatief U.A.");   // UTF-8 kept
        assertThat(parsed.rows().get(4).legalName()).isEqualTo("Zon & Zo - ERD B.V.");    // &amp; decoded
    }

    @Test
    void rejectsRenamedColumns() throws IOException {
        String renamed = sample().replace(">Organisation<", ">Organization<");

        assertThatThrownBy(() -> IndRegisterParser.parse(renamed))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("found 0");
    }

    @Test
    void rejectsPageWithoutTheDateSentence() throws IOException {
        String noDate = sample().replace("last updated on 1 December 2026", "updated monthly");

        assertThatThrownBy(() -> IndRegisterParser.parse(noDate))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("last updated");
    }

    @Test
    void keepsOrganisationsWithoutAKvkNumber() throws IOException {
        // The real page has 4 of these, e.g. "JETRO Amsterdam" with an &nbsp; cell.
        String noKvk = sample().replace("<td>31047344</td>", "<td>&nbsp;</td>");

        RegisterRow row = IndRegisterParser.parse(noKvk).rows().get(2);

        assertThat(row.legalName()).isEqualTo("Booking.com B.V.");
        assertThat(row.sourceRef()).isNull();
    }

    @Test
    void rejectsKvkCellWithOtherText() throws IOException {
        String broken = sample().replace("<td>31047344</td>", "<td>Amsterdam</td>");

        assertThatThrownBy(() -> IndRegisterParser.parse(broken))
                .isInstanceOf(SourceFormatException.class)
                .hasMessageContaining("Booking.com");
    }
}
