package com.sponsorcheck.ingest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

/**
 * Settings shared by every register download (DECISIONS.md D42).
 *
 * <p>Every source builds its client from Spring Boot's {@code RestClient.Builder}, and Boot applies
 * each {@link RestClientCustomizer} bean to that builder. So this one bean reaches all of them.
 */
@Configuration
public class HttpClientConfig {

    /**
     * Says who we are instead of the JDK's default "Java-http-client/21". Some government sites sit
     * behind CDNs (dol.gov uses Akamai) that refuse anonymous library user agents. We name the app
     * honestly rather than pretend to be a browser: if a site still refuses, that is its decision.
     */
    @Bean
    RestClientCustomizer userAgent(@Value("${sponsorcheck.http.user-agent}") String userAgent) {
        return builder -> builder.defaultHeader(HttpHeaders.USER_AGENT, userAgent);
    }
}
