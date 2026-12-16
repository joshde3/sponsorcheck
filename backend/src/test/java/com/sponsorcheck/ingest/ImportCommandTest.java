package com.sponsorcheck.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;

/** No database: the importer is a mock, so this only tests which registers run and the exit code. */
class ImportCommandTest {

    private final RegisterImporter importer = mock(RegisterImporter.class);
    private final RegisterSource gb = source("GB");
    private final RegisterSource nl = source("NL");

    private ImportCommand command(String countries) {
        return new ImportCommand(importer, List.of(gb, nl), countries, "");
    }

    @Test
    void allRegistersSucceededMeansExitZero() {
        when(importer.run(any())).thenReturn(new ImportResult(ImportResult.Status.SUCCEEDED, 1, null));

        ImportCommand cmd = command("GB, nl");
        cmd.run(new DefaultApplicationArguments());

        verify(importer).run(gb);
        verify(importer).run(nl);
        assertThat(cmd.getExitCode()).isZero();
    }

    @Test
    void oneFailedRegisterFailsTheRunButTheOthersStillImport() {
        when(importer.run(gb)).thenReturn(new ImportResult(ImportResult.Status.REJECTED, 3, "too few rows"));
        when(importer.run(nl)).thenReturn(new ImportResult(ImportResult.Status.SUCCEEDED, 13128, null));

        ImportCommand cmd = command("GB,NL");
        cmd.run(new DefaultApplicationArguments());

        verify(importer).run(nl);
        assertThat(cmd.getExitCode()).isEqualTo(1);
    }

    @Test
    void aCrashingRegisterDoesNotStopTheOnesAfterIt() {
        when(importer.run(gb)).thenThrow(new IllegalStateException("database went away"));
        when(importer.run(nl)).thenReturn(new ImportResult(ImportResult.Status.SUCCEEDED, 13128, null));

        ImportCommand cmd = command("GB,NL");
        cmd.run(new DefaultApplicationArguments());

        verify(importer).run(nl);
        assertThat(cmd.getExitCode()).isEqualTo(1);
    }

    @Test
    void aSkippedRegisterCountsAsFine() {
        when(importer.run(gb)).thenReturn(new ImportResult(ImportResult.Status.SUCCEEDED, 1, null));
        when(importer.run(nl)).thenReturn(new ImportResult(ImportResult.Status.SKIPPED, 0, "fresh"));

        ImportCommand cmd = command("GB,NL");
        cmd.run(new DefaultApplicationArguments());

        assertThat(cmd.getExitCode()).isZero();
    }

    @Test
    void unknownCountryStopsBeforeAnyDownload() {
        assertThatThrownBy(() -> command("GB,XX").run(new DefaultApplicationArguments()))
                .hasMessageContaining("XX");
        verify(importer, never()).run(any());
    }

    private static RegisterSource source(String country) {
        RegisterSource source = mock(RegisterSource.class);
        when(source.country()).thenReturn(country);
        return source;
    }
}
