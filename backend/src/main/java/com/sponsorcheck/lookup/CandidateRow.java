package com.sponsorcheck.lookup;

import java.time.LocalDate;

/**
 * One register row that matched the query, with how close it was (1.0 = same normalised name).
 * recentCount is set only for count-based data (IE D37, US D39).
 */
record CandidateRow(String legalName, String town, String route, String rating, Integer recentCount,
                    LocalDate dataAsOf, double score) {
}
