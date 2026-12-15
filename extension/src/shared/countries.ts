/**
 * Which countries we can answer for, and what to say for the rest (D2, D29).
 * The extension decides this itself, so a job in a country with no register never calls the API.
 */
export type RegisterInfo =
  // imported and live; notFoundNote replaces the default "Not found" explanation where the list
  // is optional for sponsoring (D38)
  | { kind: 'register'; label: string; notFoundNote?: string }
  | { kind: 'planned'; label: string } // on the roadmap, not imported yet
  | { kind: 'none'; note: string; link?: { text: string; href: string } };

const REGISTERS: Record<string, RegisterInfo> = {
  GB: { kind: 'register', label: 'UK sponsor register' },
  NL: { kind: 'register', label: 'Dutch IND register of recognised sponsors' },
  IE: { kind: 'register', label: 'Irish employment permit statistics' },
  US: { kind: 'register', label: 'US H-1B filings (Department of Labor)' },
  CA: { kind: 'register', label: 'Canadian LMIA approvals (ESDC)' },
  DK: {
    kind: 'register',
    label: 'Danish Fast-track Scheme list',
    notFoundNote:
      'Certification is optional in Denmark: any employer can hire through the Pay Limit or Positive List schemes. Certified companies get faster processing.',
  },
  DE: {
    kind: 'none',
    note: 'Germany has no official public list of visa sponsors. Most skilled-worker routes need a job offer, not a licensed employer.',
    link: { text: 'EU Blue Card in Germany', href: 'https://www.make-it-in-germany.com/en/visa-residence/types/eu-blue-card' },
  },
};

export function registerFor(country: string): RegisterInfo {
  return (
    REGISTERS[country] ?? {
      kind: 'none',
      note: 'There is no public register of visa sponsors for this country that Sponsor Check can read. Ask the employer whether they sponsor work visas.',
    }
  );
}

/** "GB" -> "United Kingdom", using the browser's own country names. */
export function countryName(code: string): string {
  try {
    return new Intl.DisplayNames(['en'], { type: 'region' }).of(code) ?? code;
  } catch {
    return code;
  }
}

/** Countries offered in the popup's picker: ours first, then common destinations for job seekers. */
export const PICKER_COUNTRIES = ['GB', 'NL', 'IE', 'DK', 'DE', 'IN', 'US', 'CA', 'AU', 'SG', 'AE', 'FR', 'ES', 'PL'];
