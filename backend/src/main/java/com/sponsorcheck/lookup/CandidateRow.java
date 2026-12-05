package com.sponsorcheck.lookup;

import java.time.LocalDate;

/** One register row that matched the query, with how close it was (1.0 = same normalised name). */
record CandidateRow(String legalName, String town, String route, String rating, LocalDate dataAsOf, double score) {
}
