import { countryName, registerFor } from './countries';
import type { PostingSignal } from '../detect/posting';
import type { CheckResponse, CheckResult } from './types';

/**
 * Turns a check result into the words on the badge and popup. Kept in one place because each
 * country needs its own meaning (D2, D29): the UK register is a licence list, Ireland's data will
 * only be permit counts, and most countries have no public list at all.
 */
export interface Verdict {
  tone: 'yes' | 'maybe' | 'no' | 'none';
  /** The answer in a word or two, shown large so it can be read at a glance (D31). */
  label: string;
  headline: string;
  detail: string;
  link?: { text: string; href: string };
}

/**
 * @param posting what the job post says about sponsorship (D33). It only decides the verdict where
 *   the country has no register we read (D36); where we have a register, the register decides.
 */
export function verdictFor(result: CheckResult, posting: PostingSignal | null = null): Verdict {
  switch (result.status) {
    case 'error':
      return { tone: 'none', label: "Couldn't check", headline: 'Sponsor Check', detail: result.error };
    case 'unknown-country':
      return {
        tone: 'none',
        label: 'Pick a country',
        headline: "Couldn't tell which country this job is in",
        detail: 'Click the Sponsor Check icon and pick the country to check.',
      };
    case 'no-register': {
      const info = registerFor(result.country);
      const name = countryName(result.country);
      const fromPost = postingVerdict(name, posting);
      if (fromPost) return fromPost;
      if (info.kind === 'planned') {
        return { tone: 'none', label: 'Coming soon', headline: `${name}: coming soon`, detail: `Sponsor Check will read the ${info.label} in a later version.` };
      }
      return {
        tone: 'none',
        label: 'No register',
        headline: `No public sponsor register for ${name}`,
        detail: info.kind === 'none' ? info.note : '',
        ...(info.kind === 'none' && info.link ? { link: info.link } : {}),
      };
    }
    case 'answer':
      break;
  }

  const r = result.response;
  const counted = COUNT_WORDING[r.country];
  if (counted) return countVerdict(r, counted);
  const info = registerFor(r.country);
  const register = info.kind === 'none' ? r.country : info.label;
  const top = r.matches[0];
  switch (r.outcome) {
    case 'MATCH':
      return { tone: 'yes', label: 'Sponsor', headline: `Licensed sponsor (${register})`, detail: top ? `${top.legalName}${top.town ? `, ${top.town}` : ''}` : '' };
    case 'POSSIBLE_MATCHES':
      return {
        tone: 'maybe',
        label: 'Maybe',
        headline: `Possible matches on the ${register}`,
        detail: `${r.matches.length} similar name${r.matches.length === 1 ? '' : 's'}. Open Sponsor Check to compare.`,
      };
    case 'NO_MATCH':
      return {
        tone: 'no',
        label: 'Not found',
        headline: `Not found on the ${register}`,
        detail: (info.kind === 'register' && info.notFoundNote) || 'The employer may be registered under a different legal name.',
      };
  }
}

/**
 * Count-based data (D37, D39, D40): no licence list, but a count of what each employer did in the last
 * 12 months. The words say exactly that, and "Not found" explains it doesn't mean "can't sponsor".
 */
interface CountWording {
  /** "Got 303 employment permits in Ireland in the last 12 months" */
  matched: (n: number | null | undefined) => string;
  dataName: string;
  notFound: string;
  notFoundDetail: string;
}

const COUNT_WORDING: Record<string, CountWording> = {
  IE: {
    matched: (n) => `Got ${permitsText(n)} in Ireland in the last 12 months`,
    dataName: 'Irish employment permit data',
    notFound: 'No Irish employment permits in the last 12 months',
    notFoundDetail: "Ireland has no sponsor licence, so any employer can apply for a permit. This only says they haven't recently, or used another legal name.",
  },
  US: {
    matched: (n) => `Filed ${h1bText(n)} in the last 12 months`,
    dataName: 'US H-1B filings',
    notFound: 'No H-1B filings in the last 12 months',
    notFoundDetail: "Any US employer can sponsor an H-1B. This only says they haven't filed recently, or filed under another legal name.",
  },
  CA: {
    matched: (n) => `Approved for ${lmiaText(n)} in the last 12 months`,
    dataName: 'Canadian LMIA data',
    notFound: 'No LMIA approvals in the last 12 months',
    notFoundDetail:
      "Canada has no sponsor licence, and some work permits (such as intra-company transfers) don't need an LMIA. This only says they had none approved recently, or used another legal name.",
  },
};

function countVerdict(r: CheckResponse, w: CountWording): Verdict {
  const top = r.matches[0];
  switch (r.outcome) {
    case 'MATCH':
      return { tone: 'yes', label: 'Sponsor', headline: w.matched(top?.recentCount), detail: top?.legalName ?? '' };
    case 'POSSIBLE_MATCHES':
      return {
        tone: 'maybe',
        label: 'Maybe',
        headline: `Possible matches in ${w.dataName}`,
        detail: `${r.matches.length} similar name${r.matches.length === 1 ? '' : 's'}. Open Sponsor Check to compare.`,
      };
    case 'NO_MATCH':
      return { tone: 'no', label: 'Not found', headline: w.notFound, detail: w.notFoundDetail };
  }
}

/** 1 -> "1 employment permit", 12 -> "12 employment permits". */
export function permitsText(n: number | null | undefined): string {
  const count = n ?? 0;
  return `${count} employment permit${count === 1 ? '' : 's'}`;
}

/** 1 -> "1 H-1B application", 40 -> "40 H-1B applications". */
export function h1bText(n: number | null | undefined): string {
  const count = n ?? 0;
  return `${count} H-1B application${count === 1 ? '' : 's'}`;
}

/** 1 -> "1 foreign worker position (LMIA)", 5 -> "5 foreign worker positions (LMIA)". */
export function lmiaText(n: number | null | undefined): string {
  const count = n ?? 0;
  return `${count} foreign worker position${count === 1 ? '' : 's'} (LMIA)`;
}

const COUNT_TEXT: Record<string, (n: number) => string> = { US: h1bText, CA: lmiaText };

/** The per-match line in the popup, for count-based data. */
export function recentCountText(country: string, n: number): string {
  return `${(COUNT_TEXT[country] ?? permitsText)(n)} in the last 12 months`;
}

/**
 * D36: with no register to check, the job post's own words are the best evidence there is, so a
 * clear "we sponsor" turns the verdict green and a clear "no sponsorship" turns it red. The headline
 * says the answer comes from the post, and the quote is shown underneath.
 */
function postingVerdict(countryName: string, posting: PostingSignal | null): Verdict | null {
  if (posting?.stance === 'offers') {
    return {
      tone: 'yes',
      label: 'Sponsor',
      headline: 'The job post offers visa sponsorship',
      detail: `${countryName} has no public sponsor register we can check, so this is the employer's own statement.`,
    };
  }
  if (posting?.stance === 'no-sponsorship') {
    return {
      tone: 'no',
      label: 'No sponsorship',
      headline: 'The job post says it does not sponsor visas',
      detail: `${countryName} has no public sponsor register we can check, so this is the employer's own statement.`,
    };
  }
  return null;
}

/** "2026-11-19" -> "19 Nov 2026". Parsed by hand so the user's time zone can't shift the day. */
export function formatDate(iso: string): string {
  const [y, m, d] = iso.split('-').map(Number);
  const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  return y && m && d ? `${d} ${months[m - 1]} ${y}` : iso;
}

/**
 * One line on what the job post says (D33), shown under the register verdict. It never changes the
 * verdict itself: the register is official, the post is the employer's own words for this one job.
 */
export function postingLine(posting: PostingSignal): { lead: string; quote: string } {
  const lead = {
    offers: 'The job post says it offers sponsorship:',
    'no-sponsorship': 'The job post says no sponsorship:',
    'right-to-work': 'The job post asks for an existing right to work:',
  }[posting.stance];
  return { lead, quote: `“${posting.quote}”` };
}

/** How a candidate matched, in words, for the popup's list. */
export function matchTypeLabel(matchType: 'EXACT' | 'SIMILAR' | 'BRAND', score: number): string {
  if (matchType === 'EXACT') return 'Exact name';
  if (matchType === 'BRAND') return 'Same brand';
  return `${Math.round(score * 100)}% similar`;
}
