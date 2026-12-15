import { describe, expect, it } from 'vitest';
import { showResult } from '../src/content/badge';
import type { CheckResponse } from '../src/shared/types';
import { formatDate, recentCountText, verdictFor } from '../src/shared/wording';

const match: CheckResponse = {
  country: 'GB',
  query: 'Monzo Bank',
  outcome: 'MATCH',
  dataAsOf: '2026-11-19',
  matches: [{ legalName: 'Monzo Bank Limited', town: 'London', matchType: 'EXACT', score: 1, routes: [{ route: 'Skilled Worker', rating: 'Worker (A rating)' }] }],
};

describe('wording', () => {
  it('says "Licensed sponsor" only for a MATCH', () => {
    expect(verdictFor({ status: 'answer', response: match })).toMatchObject({ tone: 'yes', label: 'Sponsor', headline: 'Licensed sponsor (UK sponsor register)', detail: 'Monzo Bank Limited, London' });
    expect(verdictFor({ status: 'answer', response: { ...match, outcome: 'POSSIBLE_MATCHES' } }).headline).not.toContain('Licensed');
    expect(verdictFor({ status: 'answer', response: { ...match, outcome: 'NO_MATCH', matches: [] } }).tone).toBe('no');
  });

  it('formats the register date without time-zone shifts', () => {
    expect(formatDate('2026-11-19')).toBe('19 Nov 2026');
  });
});

describe('badge', () => {
  it('shows the verdict, the date and the disclaimer inside a shadow root', () => {
    showResult(document, 'Monzo', { status: 'answer', response: match });
    const text = document.getElementById('sponsor-check-badge')!.shadowRoot!.textContent!;
    expect(text).toContain('Licensed sponsor');
    expect(text).toContain('19 Nov 2026');
    expect(text).toContain('Not legal advice');
  });

  it('treats a company name as text, never as HTML', () => {
    const evil = '<img src=x onerror="alert(1)">';
    showResult(document, evil, { status: 'answer', response: { ...match, matches: [{ ...match.matches[0]!, legalName: evil }] } });
    const shadow = document.getElementById('sponsor-check-badge')!.shadowRoot!;
    expect(shadow.querySelector('img')).toBeNull();
    expect(shadow.textContent).toContain(evil);
  });
});

describe('countries without a register', () => {
  it('says plainly that India has no public sponsor register, without a "not found"', () => {
    const v = verdictFor({ status: 'no-register', country: 'IN' });
    expect(v).toMatchObject({ tone: 'none', headline: 'No public sponsor register for India' });
  });

  describe('countries without a register (D36)', () => {
    const offers = { stance: 'offers' as const, quote: 'We offer visa sponsorship for this role.' };
    const refuses = { stance: 'no-sponsorship' as const, quote: 'We are unable to offer visa sponsorship.' };

    it('turns green when the job post offers sponsorship', () => {
      expect(verdictFor({ status: 'no-register', country: 'IN' }, offers)).toMatchObject({
        tone: 'yes', label: 'Sponsor', headline: 'The job post offers visa sponsorship',
      });
    });

    it('turns red when the job post refuses sponsorship', () => {
      expect(verdictFor({ status: 'no-register', country: 'DE' }, refuses)).toMatchObject({ tone: 'no', label: 'No sponsorship' });
    });

    it('stays grey when the post only asks for a right to work, or says nothing', () => {
      expect(verdictFor({ status: 'no-register', country: 'IN' }, { stance: 'right-to-work', quote: 'Must have the right to work in India.' }).tone).toBe('none');
      expect(verdictFor({ status: 'no-register', country: 'IN' }).tone).toBe('none');
    });

    it('never overrides a register answer', () => {
      const notFound = { status: 'answer' as const, response: { country: 'GB', query: 'Acme', outcome: 'NO_MATCH' as const, dataAsOf: '2026-12-01', matches: [] } };
      expect(verdictFor(notFound, offers)).toMatchObject({ tone: 'no', label: 'Not found' });
    });

    it('shows the green verdict and the quote on the badge', () => {
      showResult(document, 'Infosys', { status: 'no-register', country: 'IN' }, offers);
      const root = document.getElementById('sponsor-check-badge')!.shadowRoot!;
      expect(root.querySelector('.label')!.textContent).toBe('Sponsor');
      expect(root.textContent).toContain('We offer visa sponsorship for this role.');
    });
  });

  it('explains that Danish certification is optional when an employer is not found (D38)', () => {
    const v = verdictFor({ status: 'answer', response: { country: 'DK', query: 'Acme', outcome: 'NO_MATCH', dataAsOf: '2026-10-21', matches: [] } });
    expect(v).toMatchObject({ tone: 'no', headline: 'Not found on the Danish Fast-track Scheme list' });
    expect(v.detail).toContain('Pay Limit');
  });

  describe('United States (D39): certified H-1B filings', () => {
    const us = (outcome: 'MATCH' | 'NO_MATCH', recentCount: number | null = null) => ({
      status: 'answer' as const,
      response: {
        country: 'US', query: 'Stripe', outcome, dataAsOf: '2026-09-30',
        matches: outcome === 'MATCH'
          ? [{ legalName: 'Stripe, Inc.', town: null, matchType: 'EXACT' as const, score: 1, routes: [], recentCount }]
          : [],
      },
    });

    it('says how many H-1B applications the employer filed', () => {
      expect(verdictFor(us('MATCH', 1))).toMatchObject({ tone: 'yes', label: 'Sponsor', headline: 'Filed 1 H-1B application in the last 12 months' });
      expect(verdictFor(us('MATCH', 412)).headline).toBe('Filed 412 H-1B applications in the last 12 months');
    });

    it('explains that not found does not mean they cannot sponsor', () => {
      expect(verdictFor(us('NO_MATCH'))).toMatchObject({ tone: 'no', headline: 'No H-1B filings in the last 12 months' });
    });
  });

  describe('Canada (D40): LMIA-approved positions', () => {
    const ca = (outcome: 'MATCH' | 'NO_MATCH', recentCount: number | null = null) => ({
      status: 'answer' as const,
      response: {
        country: 'CA', query: 'Shopify', outcome, dataAsOf: '2026-06-30',
        matches: outcome === 'MATCH'
          ? [{ legalName: 'Shopify Inc.', town: null, matchType: 'EXACT' as const, score: 1, routes: [], recentCount }]
          : [],
      },
    });

    it('says how many foreign worker positions were approved', () => {
      expect(verdictFor(ca('MATCH', 1))).toMatchObject({
        tone: 'yes', label: 'Sponsor', headline: 'Approved for 1 foreign worker position (LMIA) in the last 12 months',
      });
      expect(verdictFor(ca('MATCH', 104)).headline).toBe('Approved for 104 foreign worker positions (LMIA) in the last 12 months');
      expect(recentCountText('CA', 8)).toBe('8 foreign worker positions (LMIA) in the last 12 months');
    });

    it('explains that not found does not mean they cannot hire from abroad', () => {
      const v = verdictFor(ca('NO_MATCH'));
      expect(v).toMatchObject({ tone: 'no', label: 'Not found', headline: 'No LMIA approvals in the last 12 months' });
      expect(v.detail).toContain('intra-company');
    });
  });

  describe('Ireland (D37): permit counts, not a licence', () => {
    const irish = (outcome: 'MATCH' | 'NO_MATCH', recentCount: number | null = null) => ({
      status: 'answer' as const,
      response: {
        country: 'IE', query: 'Stripe', outcome, dataAsOf: '2026-11-30',
        matches: outcome === 'MATCH'
          ? [{ legalName: 'Stripe Payments Europe Limited', town: null, matchType: 'BRAND' as const, score: 0.5, routes: [], recentCount }]
          : [],
      },
    });

    it('says how many permits the employer got', () => {
      expect(verdictFor(irish('MATCH', 1))).toMatchObject({ tone: 'yes', label: 'Sponsor', headline: 'Got 1 employment permit in Ireland in the last 12 months' });
      expect(verdictFor(irish('MATCH', 303)).headline).toBe('Got 303 employment permits in Ireland in the last 12 months');
    });

    it('explains that not found does not mean they cannot sponsor', () => {
      expect(verdictFor(irish('NO_MATCH'))).toMatchObject({ tone: 'no', headline: 'No Irish employment permits in the last 12 months' });
      expect(verdictFor(irish('NO_MATCH')).detail).toContain('no sponsor licence');
    });
  });

  it('names the Dutch register on a Dutch match, with no town', () => {
    const v = verdictFor({
      status: 'answer',
      response: {
        country: 'NL', query: 'Booking.com', outcome: 'MATCH', dataAsOf: '2026-12-01',
        matches: [{ legalName: 'Booking.com B.V.', town: null, matchType: 'EXACT', score: 1, routes: [] }],
      },
    });
    expect(v).toMatchObject({ label: 'Sponsor', headline: 'Licensed sponsor (Dutch IND register of recognised sponsors)', detail: 'Booking.com B.V.' });
  });

  it('links Germany to the EU Blue Card page, as a real link with no opener', () => {
    showResult(document, 'Siemens', { status: 'no-register', country: 'DE' });
    const a = document.getElementById('sponsor-check-badge')!.shadowRoot!.querySelector('a')!;
    expect(a.href).toContain('make-it-in-germany.com');
    expect(a.rel).toContain('noopener');
  });

  it('asks the user to pick a country when the page did not say', () => {
    expect(verdictFor({ status: 'unknown-country' }).headline).toContain("Couldn't tell which country");
  });
});

