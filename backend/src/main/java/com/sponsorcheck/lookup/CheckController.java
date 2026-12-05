package com.sponsorcheck.lookup;

import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * {@code GET /v1/check?country=GB&name=Monzo%20Bank} — the endpoint the extension calls.
 *
 * <p>GET, not POST: it reads data and changes nothing, so it can be cached by the browser and CDNs later.
 * Errors come back as RFC 9457 problem details (spring.mvc.problemdetails.enabled).
 */
@RestController
public class CheckController {

    /** Longer than any real company name; stops someone sending megabytes into the trigram query. */
    static final int MAX_NAME_LENGTH = 200;

    private final LookupService lookup;

    public CheckController(LookupService lookup) {
        this.lookup = lookup;
    }

    @GetMapping("/v1/check")
    public CheckResponse check(@RequestParam String country, @RequestParam String name) {
        if (name.length() > MAX_NAME_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "name is longer than " + MAX_NAME_LENGTH + " characters");
        }
        return lookup.check(country.strip().toUpperCase(Locale.ROOT), name.strip());
    }
}
