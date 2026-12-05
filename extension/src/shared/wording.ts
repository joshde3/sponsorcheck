import type { CheckResponse } from './types';

/**
 * Turns an API answer into the words on the badge. Kept in one place because each country
 * needs its own meaning (D2): the UK register is a licence list, Ireland's data will only be permit counts.
 */
export interface Verdict {
  tone: 'yes' | 'maybe' | 'no';
  headline: string;
  detail: string;
}

const COUNTRY_NAMES: Record<string, string> = { GB: 'UK' };

export function verdictFor(r: CheckResponse): Verdict {
  const register = `${COUNTRY_NAMES[r.country] ?? r.country} sponsor register`;
  const top = r.matches[0];
  switch (r.outcome) {
    case 'MATCH':
      return {
        tone: 'yes',
        headline: `Licensed sponsor (${register})`,
        detail: top ? `${top.legalName}${top.town ? `, ${top.town}` : ''}` : '',
      };
    case 'POSSIBLE_MATCHES':
      return {
        tone: 'maybe',
        headline: `Possible matches on the ${register}`,
        detail: `${r.matches.length} similar name${r.matches.length === 1 ? '' : 's'}. Open Sponsor Check to compare.`,
      };
    case 'NO_MATCH':
      return {
        tone: 'no',
        headline: `Not found on the ${register}`,
        detail: 'The employer may be registered under a different legal name.',
      };
  }
}

/** "2026-11-19" -> "19 Nov 2026". Parsed by hand so the user's time zone can't shift the day. */
export function formatDate(iso: string): string {
  const [y, m, d] = iso.split('-').map(Number);
  const months = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
  return y && m && d ? `${d} ${months[m - 1]} ${y}` : iso;
}
