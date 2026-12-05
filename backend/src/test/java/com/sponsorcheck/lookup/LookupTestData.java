package com.sponsorcheck.lookup;

import com.sponsorcheck.ingest.RegisterImporter;
import com.sponsorcheck.ingest.RegisterRow;
import com.sponsorcheck.ingest.RegisterSource;
import com.sponsorcheck.ingest.SourceSnapshot;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A small UK register, loaded through the real importer so the names are normalised exactly as in production. */
final class LookupTestData {

    static final LocalDate DATA_AS_OF = LocalDate.of(2026, 11, 19);

    static final List<RegisterRow> ROWS = List.of(
            row("Monzo Bank Limited", "London", "Skilled Worker"),
            row("Monzo Bank Limited", "London", "Global Business Mobility: Senior or Specialist Worker"),
            row("Acme Holdings Ltd t/a Acme Foods", "Leeds", "Skilled Worker"),
            row("Deliveroo Hop Ltd", "London", "Skilled Worker"),
            row("Barclays Bank UK PLC", "London", "Skilled Worker"),
            row("Barclays Bank PLC", "London", "Skilled Worker"),
            row("Brightstar Care Ltd", "Bristol", "Skilled Worker"),
            row("Brightstar Cars Ltd", "Bath", "Skilled Worker"),
            // Same name, two different organisations in different towns.
            row("Northern Care Ltd", "Leeds", "Skilled Worker"),
            row("Northern Care Limited", "Hull", "Skilled Worker"));

    private LookupTestData() {
    }

    static void clear(JdbcClient jdbc) {
        jdbc.sql("DELETE FROM register_entry").update();
        jdbc.sql("DELETE FROM import_run").update();
    }

    static void load(RegisterImporter importer) {
        importer.run(new RegisterSource() {
            public String country() {
                return "GB";
            }

            public int minimumRows() {
                return 1;
            }

            public SourceSnapshot fetch() {
                return new SourceSnapshot(URI.create("https://example.org/register.csv"), DATA_AS_OF, ROWS);
            }
        });
    }

    private static RegisterRow row(String name, String town, String route) {
        return new RegisterRow(name, town, route, "Worker (A rating)", null, null);
    }
}
