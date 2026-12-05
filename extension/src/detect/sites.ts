import { cleanName } from './jsonLd';

/**
 * Tier 2 of company detection (D9): CSS selectors per job site.
 *
 * Needed because logged-in LinkedIn renders jobs with JavaScript and has no JSON-LD.
 * Selectors break when a site redesigns, so each site lists several, newest first, and this file
 * is the only place to fix them. The content script only runs on these hosts (D8).
 */
export interface SiteRule {
  site: string;
  hosts: RegExp;
  selectors: string[];
}

export const SITE_RULES: SiteRule[] = [
  {
    site: 'LinkedIn',
    hosts: /(^|\.)linkedin\.com$/,
    selectors: [
      '.job-details-jobs-unified-top-card__company-name a', // logged-in job view
      '.job-details-jobs-unified-top-card__company-name',
      '.jobs-unified-top-card__company-name a', // older logged-in layout
      '.topcard__org-name-link', // public (logged-out) job page
    ],
  },
  {
    site: 'Indeed',
    hosts: /(^|\.)indeed\.com$|(^|\.)indeed\.co\.uk$/,
    selectors: [
      '[data-testid="inlineHeader-companyName"] a',
      '[data-testid="inlineHeader-companyName"]',
      '[data-company-name="true"]',
    ],
  },
];

export function companyFromSiteSelectors(doc: Document, hostname: string): string | null {
  const rule = SITE_RULES.find((r) => r.hosts.test(hostname));
  if (!rule) return null;
  for (const selector of rule.selectors) {
    const text = doc.querySelector(selector)?.textContent;
    if (text && text.trim()) return cleanName(text);
  }
  return null;
}
