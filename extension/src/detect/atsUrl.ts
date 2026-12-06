/**
 * Tier 3 of company detection (D9): the web address of a careers site.
 *
 * Most employers host their job pages on an applicant tracking system (ATS), and each ATS puts
 * the employer's account name in the URL, e.g. target.wd5.myworkdayjobs.com or
 * jobs.lever.co/monzo. That name is a short id the employer chose ("target", "wellsfargo"),
 * not its legal name, so it is the last automatic guess and the popup says where it came from.
 * URL formats are part of each platform's public links, so they change far less than page markup.
 */
interface AtsRule {
  platform: string;
  /** Returns the employer's account id from the URL, or null if the URL isn't a job page of this platform. */
  extract(url: URL): string | null;
}

const firstPathSegment = (url: URL, skip: string[] = []): string | null => {
  const segment = url.pathname.split('/').filter(Boolean)[0];
  return segment && !skip.includes(segment.toLowerCase()) ? segment : null;
};

export const ATS_RULES: AtsRule[] = [
  {
    // <tenant>.wd5.myworkdayjobs.com/en-US/<site>/job/...
    platform: 'Workday',
    extract: (url) => /^([a-z0-9-]+)\.wd\d+\.myworkdayjobs\.com$/i.exec(url.hostname)?.[1] ?? null,
  },
  {
    // wd3.myworkdaysite.com/recruiting/<tenant>/<site>/job/...
    platform: 'Workday',
    extract: (url) =>
      /(^|\.)myworkdaysite\.com$/i.test(url.hostname)
        ? (/^\/recruiting\/([^/]+)/i.exec(url.pathname)?.[1] ?? null)
        : null,
  },
  {
    // boards.greenhouse.io/<company>/jobs/..., job-boards.greenhouse.io/<company>/..., or the embed form ?for=<company>
    platform: 'Greenhouse',
    extract: (url) =>
      /(^|\.)greenhouse\.io$/i.test(url.hostname)
        ? (url.searchParams.get('for') ?? firstPathSegment(url, ['embed']))
        : null,
  },
  {
    // jobs.lever.co/<company>/<job id> (also jobs.eu.lever.co)
    platform: 'Lever',
    extract: (url) => (/^jobs\.(eu\.)?lever\.co$/i.test(url.hostname) ? firstPathSegment(url) : null),
  },
  {
    // jobs.ashbyhq.com/<company>/<job id>
    platform: 'Ashby',
    extract: (url) => (/^jobs\.ashbyhq\.com$/i.test(url.hostname) ? firstPathSegment(url) : null),
  },
  {
    // jobs.smartrecruiters.com/<Company>/<job id>
    platform: 'SmartRecruiters',
    extract: (url) => (/^(jobs|careers)\.smartrecruiters\.com$/i.test(url.hostname) ? firstPathSegment(url) : null),
  },
  {
    // apply.workable.com/<company>/j/<job id>
    platform: 'Workable',
    extract: (url) => (/^apply\.workable\.com$/i.test(url.hostname) ? firstPathSegment(url, ['api']) : null),
  },
];

export function companyFromAtsUrl(href: string): string | null {
  let url: URL;
  try {
    url = new URL(href);
  } catch {
    return null;
  }
  for (const rule of ATS_RULES) {
    const id = rule.extract(url);
    if (id) return idToName(id);
  }
  return null;
}

/** "deliveroo-hop" -> "deliveroo hop", "BoschGroup" -> "Bosch Group". The server's matching does the rest. */
export function idToName(id: string): string {
  let text: string;
  try {
    text = decodeURIComponent(id);
  } catch {
    text = id;
  }
  return text
    .replace(/([a-z])([A-Z])/g, '$1 $2')
    .replace(/[-_+.]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}
