package com.sponsorcheck.ingest.us;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Counts certified H-1B labour condition applications per employer across several files (D39).
 *
 * <p>Only rows with status "Certified" and visa class "H-1B" count: not denied or withdrawn
 * applications, and not the E-3 (Australia) or H-1B1 (Chile, Singapore) classes, which are
 * country-specific. Case numbers are de-duplicated, so a case that appears in two files
 * counts once.
 */
final class LcaTally {

    private final Set<String> seenCases = new HashSet<>();
    private final Map<String, Integer> byEmployer = new LinkedHashMap<>();
    private int rowsRead;

    void add(String caseNumber, String status, String visaClass, String employer, String tradeName) {
        rowsRead++;
        if (!"certified".equals(status.strip().toLowerCase(Locale.ROOT))
                || !"h-1b".equals(visaClass.strip().toLowerCase(Locale.ROOT))
                || employer.isBlank()
                || !seenCases.add(caseNumber.strip())) {
            return;
        }
        byEmployer.merge(displayName(employer, tradeName), 1, Integer::sum);
    }

    /**
     * "Legal name t/a trade name", so the importer stores both names (as it does for UK "t/a" lines)
     * and a job post showing either one matches.
     */
    static String displayName(String employer, String tradeName) {
        String name = employer.strip();
        String dba = tradeName == null ? "" : tradeName.strip();
        return dba.isEmpty() || dba.equalsIgnoreCase(name) ? name : name + " t/a " + dba;
    }

    Map<String, Integer> byEmployer() {
        return byEmployer;
    }

    int rowsRead() {
        return rowsRead;
    }
}
