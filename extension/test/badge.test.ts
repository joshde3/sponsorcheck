import { describe, expect, it } from 'vitest';
import { showResult } from '../src/content/badge';
import type { CheckResponse } from '../src/shared/types';
import { formatDate, verdictFor } from '../src/shared/wording';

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

  it('marks Ireland as coming soon', () => {
    expect(verdictFor({ status: 'no-register', country: 'IE' }).headline).toBe('Ireland: coming soon');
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

