import { cleanName } from './jsonLd';

/**
 * Tier 2 of company detection (D9): per-site rules.
 *
 * Needed because logged-in LinkedIn renders jobs with JavaScript and has no JSON-LD.
 * Each site tries several strategies, most specific first. This file is the only place to fix
 * them when a site redesigns. The content script only runs on these hosts (D8).
 */
export interface SiteRule {
  site: string;
  hosts: RegExp;
  /** CSS selectors whose text is the company name. Fast, but tied to the site's class names. */
  selectors: string[];
  /** Elements holding the job's location line, for finding the job's country (D29). */
  locationSelectors?: string[];
  /** Strategies that don't depend on class names, tried after the selectors. */
  fallbacks?: ((doc: Document) => string | null)[];
}

export const SITE_RULES: SiteRule[] = [
  {
    site: 'LinkedIn',
    hosts: /(^|\.)linkedin\.com$/,
    selectors: [
      '.job-details-jobs-unified-top-card__company-name a', // logged-in job view (2024-2025 layout)
      '.job-details-jobs-unified-top-card__company-name',
      '.topcard__org-name-link', // public (logged-out) job page
    ],
    // LinkedIn's late-2026 layout uses generated class names that change with every release,
    // so these look at what the page means instead: links and the tab title.
    fallbacks: [companyLinkNearJobTitle, companyFromLinkedInTitle],
    // The current layout has no stable location class; the job header text (country.ts) covers it.
    locationSelectors: [
      '.job-details-jobs-unified-top-card__primary-description-container',
      '.job-details-jobs-unified-top-card__tertiary-description-container',
      '.topcard__flavor--bullet',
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
    locationSelectors: ['[data-testid="inlineHeader-companyLocation"]', '[data-testid="job-location"]'],
  },
  {
    // Company comes from the URL (atsUrl.ts); Workday marks the location with a test id.
    site: 'Workday',
    hosts: /(^|\.)myworkday(jobs|site)\.com$/,
    selectors: [],
    locationSelectors: ['[data-automation-id="locations"]'],
  },
];

export function companyFromSiteSelectors(doc: Document, hostname: string): string | null {
  const rule = SITE_RULES.find((r) => r.hosts.test(hostname));
  if (!rule) return null;
  for (const selector of rule.selectors) {
    const text = doc.querySelector(selector)?.textContent;
    if (text && text.trim()) return cleanName(text);
  }
  for (const fallback of rule.fallbacks ?? []) {
    const name = fallback(doc);
    if (name) return name;
  }
  return null;
}

/**
 * The job card shows the job title as the page's heading, with a link to the employer's
 * LinkedIn page (/company/...) right above it. Starting from the heading and widening the search
 * one parent at a time finds that link, and not the "people who work at X" links further down.
 */
export function companyLinkNearJobTitle(doc: Document): string | null {
  // All h1s before any h2: LinkedIn has hidden h2s in its header, which come first in the page.
  const headings = [...doc.querySelectorAll('h1'), ...doc.querySelectorAll('h2')];
  for (const heading of headings) {
    let scope: Element | null = heading;
    for (let level = 0; level < 6 && scope; level++) {
      scope = scope.parentElement;
      if (!scope) break;
      for (const link of scope.querySelectorAll('a[href*="/company/"]')) {
        const text = cleanName(link.textContent ?? '');
        if (text && text.length <= 120) return text; // skip logo-only links with no text
      }
    }
  }
  return null;
}

/** LinkedIn job pages are titled "<job title> | <company> | LinkedIn". Other pages have two parts. */
export function companyFromLinkedInTitle(doc: Document): string | null {
  const parts = doc.title.split(' | ').map((p) => p.trim());
  if (parts.length >= 3 && parts[parts.length - 1] === 'LinkedIn') {
    const company = parts[parts.length - 2];
    if (company) return cleanName(company);
  }
  return null;
}

export function locationSelectorsFor(hostname: string): string[] {
  return SITE_RULES.find((r) => r.hosts.test(hostname))?.locationSelectors ?? [];
}
