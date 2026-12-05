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
    expect(verdictFor(match)).toMatchObject({ tone: 'yes', headline: 'Licensed sponsor (UK sponsor register)', detail: 'Monzo Bank Limited, London' });
    expect(verdictFor({ ...match, outcome: 'POSSIBLE_MATCHES' }).headline).not.toContain('Licensed');
    expect(verdictFor({ ...match, outcome: 'NO_MATCH', matches: [] }).tone).toBe('no');
  });

  it('formats the register date without time-zone shifts', () => {
    expect(formatDate('2026-11-19')).toBe('19 Nov 2026');
  });
});

describe('badge', () => {
  it('shows the verdict, the date and the disclaimer inside a shadow root', () => {
    showResult(document, 'Monzo', { ok: true, response: match });
    const text = document.getElementById('sponsor-check-badge')!.shadowRoot!.textContent!;
    expect(text).toContain('Licensed sponsor');
    expect(text).toContain('19 Nov 2026');
    expect(text).toContain('Not legal advice');
  });

  it('treats a company name as text, never as HTML', () => {
    const evil = '<img src=x onerror="alert(1)">';
    showResult(document, evil, { ok: true, response: { ...match, matches: [{ ...match.matches[0]!, legalName: evil }] } });
    const shadow = document.getElementById('sponsor-check-badge')!.shadowRoot!;
    expect(shadow.querySelector('img')).toBeNull();
    expect(shadow.textContent).toContain(evil);
  });
});
