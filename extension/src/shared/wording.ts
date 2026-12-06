import { countryName, registerFor } from './countries';
import type { PostingSignal } from '../detect/posting';
import type { CheckResult } from './types';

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

export function verdictFor(result: CheckResult): Verdict {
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
      return { tone: 'no', label: 'Not found', headline: `Not found on the ${register}`, detail: 'The employer may be registered under a different legal name.' };
  }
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
