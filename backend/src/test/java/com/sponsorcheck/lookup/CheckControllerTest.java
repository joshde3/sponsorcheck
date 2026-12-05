package com.sponsorcheck.lookup;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sponsorcheck.TestcontainersConfig;
import com.sponsorcheck.ingest.RegisterImporter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** The HTTP contract the extension depends on: URL, parameters, JSON shape and error format. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfig.class)
class CheckControllerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    RegisterImporter importer;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void loadRegister() {
        LookupTestData.clear(jdbc);
        LookupTestData.load(importer);
    }

    @AfterEach
    void cleanUp() {
        LookupTestData.clear(jdbc);   // the Spring context and database are shared with other test classes
    }

    @Test
    void returnsGroupedMatchAsJson() throws Exception {
        mvc.perform(get("/v1/check").param("country", "gb").param("name", "Monzo Bank Ltd"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.country").value("GB"))
                .andExpect(jsonPath("$.outcome").value("MATCH"))
                .andExpect(jsonPath("$.dataAsOf").value("2026-11-19"))
                .andExpect(jsonPath("$.matches[0].legalName").value("Monzo Bank Limited"))
                .andExpect(jsonPath("$.matches[0].matchType").value("EXACT"))
                .andExpect(jsonPath("$.matches[0].routes.length()").value(2));
    }

    @Test
    void missingNameIsBadRequest() throws Exception {
        mvc.perform(get("/v1/check").param("country", "GB"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unsupportedCountryIsProblemDetail() throws Exception {
        mvc.perform(get("/v1/check").param("country", "DE").param("name", "Siemens"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("country not supported yet: DE"));
    }

    @Test
    void overlongNameIsRejected() throws Exception {
        mvc.perform(get("/v1/check").param("country", "GB").param("name", "a".repeat(201)))
                .andExpect(status().isBadRequest());
    }
}
