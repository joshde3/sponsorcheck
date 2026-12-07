package com.sponsorcheck.lookup;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The read-side SQL for lookups. Plain SQL so each query can be checked with EXPLAIN (DECISIONS.md D18). */
@Repository
class RegisterQueries {

    /** Rows, not companies: one company has a row per route, so 50 rows is still several companies. */
    static final int MAX_CANDIDATE_ROWS = 50;

    private final JdbcClient jdbc;

    RegisterQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Tier 1: the normalised names are identical. Uses the B-tree index on (country, normalised_name). */
    List<CandidateRow> findExact(String country, String normalisedName) {
        return jdbc.sql("""
                        SELECT legal_name, town, route, rating, permits_issued, data_as_of, 1.0 AS score
                        FROM register_entry
                        WHERE country = :country AND normalised_name = :name
                        ORDER BY legal_name, route
                        LIMIT :limit
                        """)
                .param("country", country)
                .param("name", normalisedName)
                .param("limit", MAX_CANDIDATE_ROWS)
                .query(CandidateRow.class)
                .list();
    }

    /**
     * Tier 2: trigram similarity. The {@code %} operator is "similarity above pg_trgm.similarity_threshold
     * (default 0.3)", and it is what lets Postgres use the GIN trigram index instead of scoring every row.
     * Calling similarity() alone in the WHERE clause would not use the index.
     */
    List<CandidateRow> findSimilar(String country, String normalisedName) {
        return jdbc.sql("""
                        SELECT legal_name, town, route, rating, permits_issued, data_as_of,
                               similarity(normalised_name, :name) AS score
                        FROM register_entry
                        WHERE country = :country AND normalised_name % :name
                        ORDER BY score DESC, legal_name, route
                        LIMIT :limit
                        """)
                .param("country", country)
                .param("name", normalisedName)
                .param("limit", MAX_CANDIDATE_ROWS)
                .query(CandidateRow.class)
                .list();
    }

    /** Date of the data currently loaded for a country, or empty if it was never imported. */
    Optional<LocalDate> dataAsOf(String country) {
        return jdbc.sql("SELECT max(data_as_of) FROM register_entry WHERE country = :country")
                .param("country", country)
                .query(LocalDate.class)
                .optional();
    }
}
