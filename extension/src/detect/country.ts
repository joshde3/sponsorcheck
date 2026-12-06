import { cleanName } from './jsonLd';

/**
 * Finds the country a job is in (D29), so we check that country's register instead of assuming the UK.
 *
 * Sources, most reliable first:
 *  1. JSON-LD JobPosting.jobLocation.address.addressCountry (an ISO code or a name)
 *  2. the site's location line (per-site selectors, see sites.ts)
 *  3. the job header: the text around the page's main heading
 *  4. the tab title
 * Each text is matched against country names and big cities. Cities matter because many pages
 * only say "Bangalore 540065" or "London".
 */

// Lower-case names and cities per ISO 3166 code. Longer names are matched before shorter ones at the
// same position, so "Northern Ireland" is GB, not IE. Ambiguous names (Perth, Georgia) are left out.
const HINTS: Record<string, string[]> = {
  GB: ['united kingdom', 'great britain', 'uk', 'england', 'scotland', 'wales', 'northern ireland', 'london', 'manchester',
    'birmingham', 'edinburgh', 'glasgow', 'leeds', 'bristol', 'cambridge', 'oxford', 'belfast', 'cardiff', 'liverpool',
    'newcastle upon tyne', 'sheffield', 'nottingham', 'milton keynes'],
  IN: ['india', 'bengaluru', 'bangalore', 'mumbai', 'hyderabad', 'pune', 'chennai', 'new delhi', 'delhi', 'gurugram', 'gurgaon',
    'noida', 'kolkata', 'ahmedabad', 'kochi', 'karnataka', 'maharashtra', 'telangana', 'tamil nadu'],
  NL: ['netherlands', 'holland', 'amsterdam', 'rotterdam', 'utrecht', 'eindhoven', 'the hague', 'den haag'],
  IE: ['ireland', 'dublin', 'cork', 'galway', 'limerick'],
  DE: ['germany', 'deutschland', 'berlin', 'munich', 'münchen', 'hamburg', 'frankfurt', 'cologne', 'köln', 'stuttgart', 'düsseldorf'],
  US: ['united states', 'usa', 'new york', 'san francisco', 'seattle', 'boston', 'chicago', 'los angeles'],
  CA: ['canada', 'toronto', 'vancouver', 'montreal'],
  AU: ['australia', 'sydney', 'melbourne', 'brisbane'],
  SG: ['singapore'],
  AE: ['united arab emirates', 'uae', 'dubai', 'abu dhabi'],
  FR: ['france', 'paris'],
  ES: ['spain', 'madrid', 'barcelona'],
  PL: ['poland', 'warsaw', 'kraków', 'krakow'],
};

// Codes JSON-LD sometimes uses that aren't ISO alpha-2.
const CODE_ALIASES: Record<string, string> = { UK: 'GB', GBR: 'GB', IND: 'IN', USA: 'US', NLD: 'NL', IRL: 'IE', DEU: 'DE' };

const PATTERNS = Object.entries(HINTS).flatMap(([code, names]) =>
  names.map((name) => ({ code, name, regex: new RegExp(`(^|[^\\p{L}])${escape(name)}($|[^\\p{L}])`, 'iu') })),
);

function escape(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

/** The country mentioned earliest in the text (longest name wins a tie), or null. */
export function countryFromText(text: string): string | null {
  let best: { code: string; index: number; length: number } | null = null;
  for (const { code, name, regex } of PATTERNS) {
    const match = regex.exec(text);
    if (!match) continue;
    const index = match.index + match[1]!.length;
    if (!best || index < best.index || (index === best.index && name.length > best.length)) {
      best = { code, index, length: name.length };
    }
  }
  return best?.code ?? null;
}

/** An addressCountry value: "GB", "IND", "India", or {"name": "IN"}. */
export function countryFromCode(value: unknown): string | null {
  const raw = typeof value === 'object' && value !== null ? (value as Record<string, unknown>)['name'] : value;
  if (typeof raw !== 'string' || !raw.trim()) return null;
  const upper = raw.trim().toUpperCase();
  if (CODE_ALIASES[upper]) return CODE_ALIASES[upper]!;
  if (/^[A-Z]{2}$/.test(upper)) return upper;
  return countryFromText(raw);
}

export type CountrySource = 'job-data' | 'page';

export interface CountryGuess {
  country: string;
  source: CountrySource;
}

export function detectCountry(doc: Document, locationSelectors: string[]): CountryGuess | null {
  const fromJsonLd = countryFromJsonLd(doc);
  if (fromJsonLd) return { country: fromJsonLd, source: 'job-data' };

  const texts = [
    ...locationSelectors.map((s) => doc.querySelector(s)?.textContent ?? ''),
    jobHeaderText(doc),
    doc.title,
  ];
  for (const text of texts) {
    const country = text ? countryFromText(cleanName(text)) : null;
    if (country) return { country, source: 'page' };
  }
  return null;
}

function countryFromJsonLd(doc: Document): string | null {
  for (const script of doc.querySelectorAll('script[type="application/ld+json"]')) {
    let data: unknown;
    try {
      data = JSON.parse(script.textContent ?? '');
    } catch {
      continue;
    }
    for (const posting of jobPostings(data, 0)) {
      const locations = [posting['jobLocation'], posting['applicantLocationRequirements']].flat();
      for (const location of locations) {
        if (!location || typeof location !== 'object') continue;
        const loc = location as Record<string, unknown>;
        const address = (loc['address'] ?? {}) as Record<string, unknown>;
        const country =
          countryFromCode(address['addressCountry']) ??
          countryFromText([address['addressLocality'], address['addressRegion'], loc['name']].filter((v) => typeof v === 'string').join(', '));
        if (country) return country;
      }
    }
  }
  return null;
}

function* jobPostings(node: unknown, depth: number): Generator<Record<string, unknown>> {
  if (depth > 5 || node === null || typeof node !== 'object') return;
  if (Array.isArray(node)) {
    for (const item of node) yield* jobPostings(item, depth + 1);
    return;
  }
  const obj = node as Record<string, unknown>;
  const type = obj['@type'];
  if (type === 'JobPosting' || (Array.isArray(type) && type.includes('JobPosting'))) yield obj;
  yield* jobPostings(obj['@graph'], depth + 1);
}

/**
 * The text around the page's main heading: the largest parent of the first h1 that is still short
 * (under 1,500 characters). That is the job's header card on LinkedIn and Workday, which holds the
 * location line, without reaching the footer or "similar jobs in London" lists.
 */
export function jobHeaderText(doc: Document): string {
  const heading = doc.querySelector('h1');
  if (!heading) return '';
  let best = heading.textContent ?? '';
  let scope: Element | null = heading.parentElement;
  for (let level = 0; level < 6 && scope; level++, scope = scope.parentElement) {
    const text = scope.textContent ?? '';
    if (text.length > 1500) break;
    best = text;
  }
  return best;
}
