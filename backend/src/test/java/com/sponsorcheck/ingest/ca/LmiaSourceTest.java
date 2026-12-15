package com.sponsorcheck.ingest.ca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.SourceFormatException;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.io.IOException;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** No network: the CKAN JSON and the spreadsheets are served by MockRestServiceServer. */
class LmiaSourceTest {

    static final String BASE = "https://open.canada.ca";
    static final String FILES = BASE + "/data/dataset/" + LmiaSource.DATASET_ID + "/resource/";
    static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    static String file(String quarter, String lang) {
        return FILES + "id-" + quarter + "-" + lang + "/download/tfwp_" + quarter + "_pos_" + lang + ".xlsx";
    }

    /** Shaped like the real package_show answer: old CSVs, French twins, resources oldest first. */
    static String packageJson(String... quarters) {
        StringBuilder resources = new StringBuilder("""
                {"name": "2015 positive employers", "format": "CSV", "url": "%sold/download/2015_positive_employers_en.csv"}"""
                .formatted(FILES));
        for (String q : quarters) {
            resources.append(",\n{\"format\": \"XLSX\", \"language\": [\"en\"], \"url\": \"").append(file(q, "en")).append("\"}");
            resources.append(",\n{\"format\": \"XLSX\", \"language\": [\"fr\"], \"url\": \"").append(file(q, "fr")).append("\"}");
        }
        return """
                {"help": "...", "success": true, "result": {"id": "%s", "resources": [%s]}}
                """.formatted(LmiaSource.DATASET_ID, resources);
    }

    @Test
    void addsUpTheNewestFourQuarters() throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(BASE + LmiaSource.PACKAGE_PATH))
                .andRespond(withSuccess(packageJson("2025q1", "2025q2", "2025q3", "2025q4", "2026q1", "2026q2"),
                        MediaType.APPLICATION_JSON));
        // Newest first; two quarters reuse each sample so the totals are easy to check.
        for (String[] q : new String[][] {{"2026q2", "tfwp-2026q2-sample.xlsx"}, {"2026q1", "tfwp-2026q2-sample.xlsx"},
                {"2025q4", "tfwp-2025q3-sample.xlsx"}, {"2025q3", "tfwp-2025q3-sample.xlsx"}}) {
            server.expect(requestTo(file(q[0], "en"))).andRespond(withSuccess(LmiaFileParserTest.resource(q[1]), XLSX));
        }

        SourceSnapshot snapshot = new LmiaSource(builder, BASE).fetch();

        assertThat(snapshot.dataAsOf()).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(snapshot.sourceUrl()).isEqualTo(URI.create(file("2026q2", "en")));
        Map<String, Integer> positions = snapshot.rows().stream()
                .collect(Collectors.toMap(RegisterRow::legalName, RegisterRow::recentCount));
        assertThat(positions)
                .hasSize(8)
                .containsEntry("Amazon Development Centre Canada ULC", 2 * 19 + 2 * 33)
                .containsEntry("Shopify Inc.", 8)
                .containsEntry("Cougar Helicopters Inc.", 2);
        assertThat(snapshot.rows()).allSatisfy(row -> {
            assertThat(row.town()).isNull();
            assertThat(row.route()).isNull();
        });
        server.verify();
    }

    @Test
    void picksTheNewestFourWhateverTheOrderInTheJson() {
        List<LmiaSource.QuarterFile> files = LmiaSource.latestQuarters(parse(
                packageJson("2026q2", "2024q4", "2025q4", "2026q1", "2025q3", "2025q2")));

        assertThat(files).extracting(f -> f.year() + "q" + f.quarter())
                .containsExactly("2026q2", "2026q1", "2025q4", "2025q3");
        assertThat(files.get(2).end()).isEqualTo(LocalDate.of(2025, 12, 31));
    }

    @Test
    void rejectsAGapBetweenQuarters() {
        assertThatThrownBy(() -> LmiaSource.latestQuarters(parse(packageJson("2025q2", "2025q3", "2026q1", "2026q2"))))
                .isInstanceOf(SourceFormatException.class).hasMessageContaining("consecutive");
    }

    @Test
    void rejectsFewerThanFourEnglishFiles() {
        assertThatThrownBy(() -> LmiaSource.latestQuarters(parse(packageJson("2026q1", "2026q2"))))
                .isInstanceOf(SourceFormatException.class).hasMessageContaining("found 2");
    }

    @Test
    void rejectsAnUnsuccessfulCkanAnswer() {
        assertThatThrownBy(() -> LmiaSource.latestQuarters(new LmiaSource.Package(false, null)))
                .isInstanceOf(SourceFormatException.class);
    }

    private static LmiaSource.Package parse(String json) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(BASE + "/p")).andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
        return builder.baseUrl(BASE).build().get().uri("/p").retrieve().body(LmiaSource.Package.class);
    }
}
