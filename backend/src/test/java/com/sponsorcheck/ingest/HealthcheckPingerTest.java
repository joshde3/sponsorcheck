package com.sponsorcheck.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** No database needed: a JDK HttpServer stands in for healthchecks.io. */
class HealthcheckPingerTest {

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger failuresLeft = new AtomicInteger();
    private String baseUrl;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestURI().getPath() + " " + body);
            int status = failuresLeft.getAndDecrement() > 0 ? 500 : 200;
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/ping/abc";
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private HealthcheckPinger pinger(String url) {
        return new HealthcheckPinger(url, HttpClient.newHttpClient(), Duration.ZERO);
    }

    @Test
    void successPingsTheCheckUrlWithASummary() {
        String body = HealthcheckPinger.summary("GB", new ImportResult(ImportResult.Status.SUCCEEDED, 151274, null));

        boolean ok = pinger(baseUrl).report(true, body);

        assertThat(ok).isTrue();
        assertThat(requests).containsExactly("/ping/abc GB import SUCCEEDED: 151274 rows.");
    }

    @Test
    void rejectedAndFailedPingTheFailEndpoint() {
        pinger(baseUrl).report(false,
                HealthcheckPinger.summary("NL", new ImportResult(ImportResult.Status.REJECTED, 10, "too few rows")));
        pinger(baseUrl + "/").report(false,
                HealthcheckPinger.summary("GB", new ImportResult(ImportResult.Status.FAILED, 0, null)));

        assertThat(requests).containsExactly(
                "/ping/abc/fail NL import REJECTED: 10 rows. too few rows",
                "/ping/abc/fail GB import FAILED: 0 rows.");
    }

    @Test
    void retriesAServerErrorThenSucceeds() {
        failuresLeft.set(2);

        boolean ok = pinger(baseUrl).report(true, "GB ok");

        assertThat(ok).isTrue();
        assertThat(requests).hasSize(3);
    }

    @Test
    void givesUpQuietlyWhenHealthchecksIsDown() {
        failuresLeft.set(10);

        boolean ok = pinger(baseUrl).report(true, "GB ok");

        assertThat(ok).isFalse();
        assertThat(requests).hasSize(3);
    }

    @Test
    void unreachableHostDoesNotThrow() {
        server.stop(0);

        boolean ok = pinger(baseUrl).report(true, "GB ok");

        assertThat(ok).isFalse();
    }

    @Test
    void doesNothingWithoutAUrl() {
        HealthcheckPinger off = pinger("  ");

        assertThat(off.enabled()).isFalse();
        assertThat(off.report(true, "GB ok")).isFalse();
        assertThat(requests).isEmpty();
    }
}
