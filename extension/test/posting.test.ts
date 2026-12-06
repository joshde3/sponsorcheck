import { describe, expect, it } from 'vitest';
import { classifySentence, detectPosting } from '../src/detect/posting';

describe('what the job post says about sponsorship', () => {
  it.each([
    ['We can sponsor visas.', 'offers'],
    ['Visa sponsorship is available for this role.', 'offers'],
    ['We offer relocation and visa support.', 'offers'],
    ['We are unable to offer visa sponsorship for this position.', 'no-sponsorship'],
    ['Sponsorship is not available for this role.', 'no-sponsorship'],
    ["We can't sponsor work visas.", 'no-sponsorship'],
    ['Candidates must have the right to work in the UK.', 'right-to-work'],
    ['This role is not remote, but we sponsor Skilled Worker visas.', 'offers'], // the "not" is about remote work
  ])('%s -> %s', (sentence, stance) => {
    expect(classifySentence(sentence)).toBe(stance);
  });

  it.each([
    'We sponsor local hackathons and meetups.', // sponsoring events, not visas
    'We can help you relocate to the UK.',
    'Our average process takes around 4 weeks.',
  ])('ignores "%s"', (sentence) => {
    expect(classifySentence(sentence)).toBeNull();
  });

  it('finds "We can sponsor visas." on a Monzo-shaped Greenhouse page (list items run together in the text)', () => {
    // Shaped like job-boards.greenhouse.io/monzo/jobs/6635595: benefits as separate paragraphs, no JSON-LD.
    const doc = new DOMParser().parseFromString(
      `<main><h1>Backend Engineer</h1><div class="job__description">
        <p><strong>What's in it for you:</strong></p>
        <p>💰 £85,000 - £110,000 base salary + Incentive Awards tied to your performance</p>
        <p>✈️ We can help you relocate to the UK</p>
        <p>✅ We can sponsor visas.</p>
        <p>📍 This role can be based in our London office, but we're open to distributed working within the UK.</p>
      </div></main>`,
      'text/html',
    );
    expect(detectPosting(doc)).toEqual({ stance: 'offers', quote: 'We can sponsor visas.' });
  });

  it('prefers "no sponsorship for this role" over a general "we sponsor visas"', () => {
    const doc = new DOMParser().parseFromString(
      '<p>We sponsor visas for many of our roles.</p><p>Unfortunately we cannot offer visa sponsorship for this role.</p>',
      'text/html',
    );
    expect(detectPosting(doc)?.stance).toBe('no-sponsorship');
  });

  it('reads the JSON-LD description when the page has one', () => {
    const description = '<p>Great team.</p><ul><li>Visa sponsorship available</li></ul>';
    const doc = new DOMParser().parseFromString(
      `<script type="application/ld+json">${JSON.stringify({ '@type': 'JobPosting', description })}</script><p>Nothing here.</p>`,
      'text/html',
    );
    expect(detectPosting(doc)).toEqual({ stance: 'offers', quote: 'Visa sponsorship available' });
  });

  it('returns null when the post says nothing about it', () => {
    expect(detectPosting(new DOMParser().parseFromString('<p>Great team, great snacks.</p>', 'text/html'))).toBeNull();
  });
});
