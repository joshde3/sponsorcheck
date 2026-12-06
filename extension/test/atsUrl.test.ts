import { describe, expect, it } from 'vitest';
import { companyFromAtsUrl, idToName } from '../src/detect/atsUrl';
import { detectCompany } from '../src/detect/detectCompany';

describe('careers platform web addresses', () => {
  it.each([
    // Workday: the tenant is the first part of the host name
    ['https://target.wd5.myworkdayjobs.com/en-US/targetcareers/job/Bangalore/Sr-Engineer_R0000442590', 'target'],
    ['https://wd3.myworkdaysite.com/recruiting/wellsfargo/WellsFargoJobs/job/1', 'wellsfargo'],
    // Greenhouse: first path segment, or ?for= on the embedded form
    ['https://boards.greenhouse.io/monzo/jobs/123', 'monzo'],
    ['https://job-boards.eu.greenhouse.io/deliveroo/jobs/456', 'deliveroo'],
    ['https://boards.greenhouse.io/embed/job_app?for=wise&token=1', 'wise'],
    // Lever, Ashby, SmartRecruiters, Workable: first path segment
    ['https://jobs.lever.co/deliveroo-hop/abc-123', 'deliveroo hop'],
    ['https://jobs.eu.lever.co/revolut/abc', 'revolut'],
    ['https://jobs.ashbyhq.com/Synthesia/abc', 'Synthesia'],
    ['https://jobs.smartrecruiters.com/BoschGroup/7439', 'Bosch Group'],
    ['https://apply.workable.com/marks_and_spencer/j/ABC123/', 'marks and spencer'],
  ])('%s -> %s', (url, expected) => {
    expect(companyFromAtsUrl(url)).toBe(expected);
  });

  it('ignores other sites and platform pages with no employer in them', () => {
    expect(companyFromAtsUrl('https://www.workday.com/en-us/careers.html')).toBeNull();
    expect(companyFromAtsUrl('https://www.myworkdayjobs.com/')).toBeNull();
    expect(companyFromAtsUrl('https://jobs.lever.co/')).toBeNull();
    expect(companyFromAtsUrl('https://careers.example.com/jobs/1')).toBeNull();
    expect(companyFromAtsUrl('not a url')).toBeNull();
  });

  it('turns account ids into words', () => {
    expect(idToName('acme%20foods')).toBe('acme foods');
    expect(idToName('ACME_Foods-UK')).toBe('ACME Foods UK');
  });

  it('is the last resort: JSON-LD on the page wins over the address', () => {
    const doc = new DOMParser().parseFromString(
      '<script type="application/ld+json">{"@type":"JobPosting","hiringOrganization":{"name":"Target Corporation"}}</script>',
      'text/html',
    );
    const url = 'https://target.wd5.myworkdayjobs.com/en-US/targetcareers/job/1';
    expect(detectCompany(doc, url)).toMatchObject({ name: 'Target Corporation', source: 'json-ld' });
    expect(detectCompany(new DOMParser().parseFromString('', 'text/html'), url)).toMatchObject({ name: 'target', source: 'url' });
  });
});
