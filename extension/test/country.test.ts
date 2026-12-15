import { describe, expect, it } from 'vitest';
import { checkCompany, type CheckDeps } from '../src/background/check';
import { countryFromCode, countryFromText, detectCountry } from '../src/detect/country';
import { detectCompany } from '../src/detect/detectCompany';

const page = (html: string, title = '') => {
  const doc = new DOMParser().parseFromString(`<!doctype html><html><head><title>${title}</title></head><body>${html}</body></html>`, 'text/html');
  return doc;
};
const ld = (data: unknown) => `<script type="application/ld+json">${JSON.stringify(data)}</script>`;

describe('country from text', () => {
  it.each([
    ['Bengaluru, Karnataka, India · 3 months ago', 'IN'],
    ['L4, Manyata Embassy Business Park, Outer Ring Rd, Bangalore 540065', 'IN'],
    ['London, England, United Kingdom (Hybrid)', 'GB'],
    ['Belfast, Northern Ireland', 'GB'], // "Northern Ireland" is the UK, not Ireland
    ['Dublin, County Dublin, Ireland', 'IE'],
    ['Amsterdam, North Holland, Netherlands', 'NL'],
    ['Copenhagen, Capital Region of Denmark, Denmark', 'DK'],
    ['Aarhus C', 'DK'],
    ['Remote in Berlin', 'DE'],
    ['Toronto, Ontario, Canada', 'CA'],
    ['Montréal, QC', 'CA'],
  ])('%s -> %s', (text, code) => {
    expect(countryFromText(text)).toBe(code);
  });

  it('needs whole words, so company names and other words do not count', () => {
    expect(countryFromText('Delhivery Ltd')).toBeNull();
    expect(countryFromText('Fluke Corporation')).toBeNull(); // contains "uk" inside a word
    expect(countryFromText('Software Engineer')).toBeNull();
  });

  it('reads addressCountry codes and names', () => {
    expect(countryFromCode('GB')).toBe('GB');
    expect(countryFromCode('UK')).toBe('GB');
    expect(countryFromCode('IND')).toBe('IN');
    expect(countryFromCode({ '@type': 'Country', name: 'India' })).toBe('IN');
    expect(countryFromCode('')).toBeNull();
  });
});

describe('detectCountry', () => {
  it('prefers jobLocation in JSON-LD', () => {
    const doc = page(
      ld({ '@type': 'JobPosting', hiringOrganization: { name: 'Target' }, jobLocation: [{ address: { addressLocality: 'Bangalore', addressCountry: 'IN' } }] }) +
        '<h1>Engineer, London office</h1>',
    );
    expect(detectCountry(doc, [])).toEqual({ country: 'IN', source: 'job-data' });
  });

  it("reads the site's location line, then the job header, then the tab title", () => {
    expect(detectCountry(page('<div data-testid="job-location">Manchester</div><h1>Dev</h1>'), ['[data-testid="job-location"]'])?.country).toBe('GB');
    expect(detectCountry(page('<div><a href="/company/apple/">Apple</a><h1>Engineer</h1><span>Bengaluru, Karnataka, India</span></div>'), [])?.country).toBe('IN');
    expect(detectCountry(page('<h1>Engineer</h1>', 'Engineer - Dublin | Acme'), [])?.country).toBe('IE');
  });

  it('does not read the whole page: a London footer far from the job header is ignored', () => {
    const footer = `<footer>${'Offices in London and elsewhere. '.repeat(60)}</footer>`;
    const doc = page(`<div id="root"><section><h1>Engineer</h1><p>Full time</p></section>${footer}</div>`);
    expect(detectCountry(doc, [])).toBeNull();
  });

  it('reads the LinkedIn location line when the job title is not a heading (Dec 2026 layout)', () => {
    // Shaped like linkedin.com/jobs/view/4424839439: generated classes, title in a <p>, no h1,
    // the location line under it, and the job description far below.
    const description = `<div class="k3j"><h2>About the job</h2><p>${'We are hiring engineers. '.repeat(100)}</p></div>`;
    const doc = page(
      `<main><div class="a8f2"><div class="b71c">
         <div class="c0d9"><a href="https://www.linkedin.com/company/project44/life/"><img alt="project44 logo"></a>
           <a href="https://www.linkedin.com/company/project44/life/">project44</a></div>
         <p class="d4e1"><span>Software Engineer 2</span></p>
         <div class="e5f6"><span>Bengaluru, Karnataka, India</span> · <span>Reposted 2 days ago</span> · <span>Over 100 applicants</span></div>
         <p>No response insights available yet</p>
       </div></div>${description}</main>`,
      'Software Engineer 2 | project44 | LinkedIn',
    );
    expect(detectCompany(doc, 'https://www.linkedin.com/jobs/view/4424839439/')).toMatchObject({
      name: 'project44',
      country: 'IN',
      countrySource: 'page',
    });
  });

  it('is part of detectCompany, so the Target Workday page gives India', () => {
    const doc = page('<div><h1>Sr Engineering Manager - Target India</h1><div data-automation-id="locations">Bangalore 540065</div></div>');
    expect(detectCompany(doc, 'https://target.wd5.myworkdayjobs.com/en-US/targetcareers/job/1')).toEqual({
      name: 'target',
      source: 'url',
      country: 'IN',
      countrySource: 'page',
      posting: null,
    });
  });
});

describe('checkCompany', () => {
  const calls: string[] = [];
  const deps: CheckDeps = {
    cached: async () => null,
    store: async () => undefined,
    fetch: async (country, name) => {
      calls.push(`${country}:${name}`);
      return { status: 'answer', response: { country, query: name, outcome: 'NO_MATCH', dataAsOf: '2026-11-19', matches: [] } };
    },
  };

  it('only calls the API for a country with a live register', async () => {
    expect((await checkCompany('GB', 'Target', deps)).status).toBe('answer');
    expect(await checkCompany('IN', 'Target', deps)).toEqual({ status: 'no-register', country: 'IN' });
    expect((await checkCompany('NL', 'ASML', deps)).status).toBe('answer');
    expect((await checkCompany('IE', 'Stripe', deps)).status).toBe('answer');
    expect(await checkCompany('FR', 'Total', deps)).toEqual({ status: 'no-register', country: 'FR' });
    expect(await checkCompany(null, 'Target', deps)).toEqual({ status: 'unknown-country' });
    expect(calls).toEqual(['GB:Target', 'NL:ASML', 'IE:Stripe']);
  });
});
