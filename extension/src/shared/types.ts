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
  matchType: 'EXACT' | 'SIMILAR';
  score: number;
  routes: Route[];
}

export interface CheckResponse {
  country: string;
  query: string;
  outcome: Outcome;
  dataAsOf: string; // ISO date, e.g. "2026-11-19"
  matches: SponsorMatch[];
}

/** What the service worker hands back: either the API's answer or a reason it couldn't get one. */
export type CheckResult =
  | { ok: true; response: CheckResponse }
  | { ok: false; error: string };

/** Where the company name came from, so the popup can say "found on the page" vs "typed by you". */
export type DetectionSource = 'json-ld' | 'site-selector' | 'url';

export interface Detection {
  name: string;
  source: DetectionSource;
}

// Messages between the content script, popup and service worker.
export type Message =
  | { type: 'check'; name: string; country: string }
  | { type: 'get-detection' };
