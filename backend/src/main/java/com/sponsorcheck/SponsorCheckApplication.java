package com.sponsorcheck;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SponsorCheckApplication {

    public static void main(String[] args) {
        // Run in UTC whatever the machine's zone is (D28). The Postgres driver sends the JVM's zone
        // when it connects, and Postgres rejects legacy names some Windows machines report, such as
        // "Asia/Calcutta". It also keeps timestamps and logs the same locally and on Railway.
        // Set before Spring starts, so nothing reads the old zone first. (Tests set it in build.gradle.kts.)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        var context = SpringApplication.run(SponsorCheckApplication.class, args);
        // In import mode there is no web server, so exit with the import's result (see ImportCommand).
        if (context.getEnvironment().containsProperty("sponsorcheck.import.source")) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
