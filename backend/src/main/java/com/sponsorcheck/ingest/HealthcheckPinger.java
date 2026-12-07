package com.sponsorcheck.ingest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells healthchecks.io how an import went (DECISIONS.md D6, D34).
 *
 * <p>SUCCEEDED pings the check URL, which resets its timer. REJECTED and FAILED ping
 * {@code <url>/fail}, which alerts at once instead of waiting for the grace period.
 * If the job never runs at all, no ping arrives and healthchecks.io alerts on its own:
 * that is the dead-man's switch.
 *
 * <p>A failed ping is logged and ignored. The import result is the truth, and an
 * alerting outage must not turn a good import into a failed run.
 */
public class HealthcheckPinger {

    private static final Logger log = LoggerFactory.getLogger(HealthcheckPinger.class);
    private static final int ATTEMPTS = 3;

    private final String checkUrl;
    private final HttpClient client;
    private final Duration retryDelay;

    public HealthcheckPinger(String checkUrl) {
        this(checkUrl, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                Duration.ofSeconds(2));
    }

    HealthcheckPinger(String checkUrl, HttpClient client, Duration retryDelay) {
        this.checkUrl = checkUrl == null ? "" : checkUrl.strip();
        this.client = client;
        this.retryDelay = retryDelay;
    }

    /** Off when no URL is set, e.g. on a developer's machine. */
    public boolean enabled() {
        return !checkUrl.isEmpty();
    }

    /** The URL to ping: the check itself on success, {@code /fail} otherwise. */
    String urlFor(boolean succeeded) {
        String base = checkUrl.endsWith("/") ? checkUrl.substring(0, checkUrl.length() - 1) : checkUrl;
        return succeeded ? base : base + "/fail";
    }

    /** One line per register, e.g. "GB import SUCCEEDED: 151274 rows." */
    public static String summary(String country, ImportResult result) {
        return "%s import %s: %d rows. %s".formatted(country, result.status(), result.rowCount(),
                result.message() == null ? "" : result.message()).strip();
    }

    /**
     * Sends one ping for the whole run. The body shows up in the healthchecks.io event log,
     * so an alert email says which register failed and why.
     * Returns true if healthchecks.io accepted the ping. Never throws.
     */
    public boolean report(boolean succeeded, String body) {
        if (!enabled()) {
            return false;
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(urlFor(succeeded)))
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() / 100 == 2) {
                    return true;
                }
                log.warn("Healthcheck ping got HTTP {} (attempt {}/{})", response.statusCode(), attempt, ATTEMPTS);
            } catch (IOException e) {
                log.warn("Healthcheck ping failed (attempt {}/{}): {}", attempt, ATTEMPTS, e.toString());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
            sleep();
        }
        log.error("Healthcheck ping gave up after {} attempts; the import result is unchanged", ATTEMPTS);
        return false;
    }

    private void sleep() {
        try {
            Thread.sleep(retryDelay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
