package com.sponsorcheck.ingest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Second entry point of the same app (DECISIONS.md D3): run one import, then exit.
 *
 * <pre>
 * java -jar app.jar --spring.main.web-application-type=none --sponsorcheck.import.source=GB,NL
 * </pre>
 *
 * Several registers can be listed, separated by commas. Each is imported on its own (one failing
 * leaves the others' new data live), and the run counts as successful only if all of them are.
 *
 * Railway's cron service runs exactly this command. Exit code 0 = new data is live, 1 = not.
 * If HEALTHCHECK_URL is set, the result is also reported to healthchecks.io (D6).
 */
@Component
@ConditionalOnProperty("sponsorcheck.import.source")
public class ImportCommand implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger log = LoggerFactory.getLogger(ImportCommand.class);

    private final RegisterImporter importer;
    private final List<RegisterSource> sources;
    private final String countries;
    private final HealthcheckPinger pinger;
    private int exitCode = 1;

    public ImportCommand(RegisterImporter importer, List<RegisterSource> sources,
                         @Value("${sponsorcheck.import.source}") String countries,
                         @Value("${sponsorcheck.import.healthcheck-url:}") String healthcheckUrl) {
        this.importer = importer;
        this.sources = sources;
        this.countries = countries;
        this.pinger = new HealthcheckPinger(healthcheckUrl);
    }

    @Override
    public void run(ApplicationArguments args) {
        // Look every source up first, so a typo fails before any download starts.
        List<RegisterSource> selected = Arrays.stream(countries.split(","))
                .map(String::strip)
                .filter(c -> !c.isEmpty())
                .map(this::sourceFor)
                .toList();
        boolean allSucceeded = true;
        List<String> lines = new ArrayList<>();
        for (RegisterSource source : selected) {
            ImportResult result = runOne(source);
            allSucceeded &= result.status() == ImportResult.Status.SUCCEEDED
                    || result.status() == ImportResult.Status.SKIPPED;
            lines.add(HealthcheckPinger.summary(source.country(), result));
        }
        exitCode = allSucceeded && !selected.isEmpty() ? 0 : 1;
        pinger.report(exitCode == 0, String.join("\n", lines));   // D6: never changes the exit code
    }

    /**
     * The importer already turns download and parse errors into a FAILED result. This is the last
     * safety net, for anything else (say the database drops mid-run): one register's crash must not
     * stop the ones listed after it.
     */
    private ImportResult runOne(RegisterSource source) {
        try {
            return importer.run(source);
        } catch (RuntimeException e) {
            log.error("Import of {} crashed", source.country(), e);
            return new ImportResult(ImportResult.Status.FAILED, 0, e.toString());
        }
    }

    private RegisterSource sourceFor(String country) {
        return sources.stream()
                .filter(s -> s.country().equalsIgnoreCase(country))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No register source for " + country));
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
