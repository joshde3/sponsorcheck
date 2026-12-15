import type { PostingSignal } from '../detect/posting';

// Mirrors backend/src/main/java/com/sponsorcheck/lookup/CheckResponse.java (D21).
// The two live in one repo (D13) so a change to the API contract and this file land in the same PR.

export type Outcome = 'MATCH' | 'POSSIBLE_MATCHES' | 'NO_MATCH';

export interface Route {
  route: string;
  rating: string;
}

export interface SponsorMatch {
  legalName: string;
  town: string | null;
  matchType: 'EXACT' | 'SIMILAR' | 'BRAND'; // BRAND: "Monzo" vs "Monzo Bank Ltd" (D32)
  score: number;
  routes: Route[];
  /** Count-based data only, over the 12 months up to dataAsOf. IE: permits issued (D37). US: certified H-1B filings (D39). CA: LMIA-approved positions (D40). */
  recentCount?: number | null;
}

export interface CheckResponse {
  country: string;
  query: string;
  outcome: Outcome;
  dataAsOf: string; // ISO date, e.g. "2026-11-19"
  matches: SponsorMatch[];
}

/**
 * What the service worker hands back (D29):
 *  answer          the API's answer for a country with a register
 *  no-register     the job is in a country with no register we can read (e.g. India), or one not imported yet
 *  unknown-country we couldn't tell the job's country, so the user has to pick it in the popup
 *  error           the API couldn't be reached or refused the request
 */
export type CheckResult =
  | { status: 'answer'; response: CheckResponse }
  | { status: 'no-register'; country: string }
  | { status: 'unknown-country' }
  | { status: 'error'; error: string };

/** Where the company name came from, so the popup can say "found on the page" vs "typed by you". */
export type DetectionSource = 'json-ld' | 'site-selector' | 'url';

export interface Detection {
  name: string;
  source: DetectionSource;
  /** ISO 3166 code such as "GB" or "IN", or null when the page doesn't say. */
  country: string | null;
  countrySource: 'job-data' | 'page' | null;
  /** What the job post itself says about sponsorship (D33), or null when it says nothing. */
  posting: PostingSignal | null;
}

// Messages between the content script, popup and service worker.
export type Message =
  // posting only colours the toolbar mark where there is no register (D36); the API never sees it.
  | { type: 'check'; name: string; country: string | null; posting?: PostingSignal | null }
  | { type: 'get-detection' };
