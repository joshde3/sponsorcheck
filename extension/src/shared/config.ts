// API_BASE is replaced at build time by esbuild (see build.mjs), so the same source builds
// a local-development extension (http://localhost:8080) and a production one (the Railway URL).
declare const __API_BASE__: string;

export const API_BASE: string = __API_BASE__;

/** Only the UK is imported so far (weekend 4 adds NL and IE). */
export const DEFAULT_COUNTRY = 'GB';

export const DISCLAIMER =
  'Based on public government registers. Not legal advice. Always confirm sponsorship with the employer.';
