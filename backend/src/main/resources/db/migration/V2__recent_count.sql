-- permits_issued was Irish-only. The US data (D39) also counts something per employer over the last
-- 12 months: certified H-1B filings. One generic column, explained per country in CheckResponse.
ALTER TABLE register_entry RENAME COLUMN permits_issued TO recent_count;
COMMENT ON COLUMN register_entry.recent_count IS
    'Last 12 months. IE: employment permits issued (D37). US: certified H-1B labour condition applications (D39).';
