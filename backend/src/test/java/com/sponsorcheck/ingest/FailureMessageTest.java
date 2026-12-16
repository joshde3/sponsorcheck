package com.sponsorcheck.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

/** The FAILED message must say what actually went wrong, not just "null". */
class FailureMessageTest {

    @Test
    void namesTheRootCauseWhenSpringWrapsAMessagelessNetworkError() {
        var e = new ResourceAccessException("I/O error on GET request for \"https://nyidanmark.dk/x\": null",
                new java.io.IOException(new ConnectException()));

        assertThat(RegisterImporter.describe(e))
                .startsWith("org.springframework.web.client.ResourceAccessException: I/O error")
                .endsWith("(cause: java.net.ConnectException)");
    }

    @Test
    void cutsALongHttpErrorBody() {
        var e = new IllegalStateException("403 Forbidden: " + "<HTML>Access Denied</HTML>".repeat(100));

        assertThat(RegisterImporter.describe(e))
                .hasSize(RegisterImporter.MAX_MESSAGE + 3)
                .startsWith("java.lang.IllegalStateException: 403 Forbidden")
                .endsWith("...");
    }

    @Test
    void anExceptionWithoutCauseIsJustItself() {
        assertThat(RegisterImporter.describe(new IllegalStateException("boom")))
                .isEqualTo("java.lang.IllegalStateException: boom");
    }
}
