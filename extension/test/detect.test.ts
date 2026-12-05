import { describe, expect, it } from 'vitest';
import { detectCompany } from '../src/detect/detectCompany';
import { companyFromJsonLd } from '../src/detect/jsonLd';

function page(html: string): Document {
  return new DOMParser().parseFromString(`<!doctype html><html><body>${html}</body></html>`, 'text/html');
}

const ld = (data: unknown) => `<script type="application/ld+json">${JSON.stringify(data)}</script>`;

describe('JSON-LD detection', () => {
  it('reads hiringOrganization.name from a JobPosting', () => {
    const doc = page(ld({ '@type': 'JobPosting', hiringOrganization: { '@type': 'Organization', name: 'Monzo Bank Ltd' } }));
    expect(companyFromJsonLd(doc)).toBe('Monzo Bank Ltd');
  });

  it('accepts hiringOrganization as a plain string, @type as an array, and @graph containers', () => {
    expect(companyFromJsonLd(page(ld({ '@type': 'JobPosting', hiringOrganization: 'Acme' })))).toBe('Acme');
    expect(companyFromJsonLd(page(ld({ '@type': ['JobPosting'], hiringOrganization: { name: 'Acme' } })))).toBe('Acme');
    const graph = { '@context': 'https://schema.org', '@graph': [{ '@type': 'WebPage' }, { '@type': 'JobPosting', hiringOrganization: { name: 'Acme' } }] };
    expect(companyFromJsonLd(page(ld(graph)))).toBe('Acme');
  });

  it('skips broken JSON and non-job blocks, then finds the job posting', () => {
    const doc = page(
      '<script type="application/ld+json">{ not json</script>' +
        ld({ '@type': 'Organization', name: 'Indeed' }) +
        ld({ '@type': 'JobPosting', hiringOrganization: { name: 'Marks &amp; Spencer  plc' } }),
    );
    expect(companyFromJsonLd(doc)).toBe('Marks & Spencer plc');
  });

  it('returns null when there is no JobPosting', () => {
    expect(companyFromJsonLd(page(ld({ '@type': 'Organization', name: 'LinkedIn' })))).toBeNull();
  });
});

describe('detectCompany', () => {
  it('prefers JSON-LD over site selectors', () => {
    const doc = page(
      ld({ '@type': 'JobPosting', hiringOrganization: { name: 'From JSON-LD' } }) +
        '<div data-testid="inlineHeader-companyName"><a>From selector</a></div>',
    );
    expect(detectCompany(doc, 'uk.indeed.com')).toEqual({ name: 'From JSON-LD', source: 'json-ld' });
  });

  it('falls back to the LinkedIn selector when there is no JSON-LD', () => {
    const doc = page('<div class="job-details-jobs-unified-top-card__company-name"><a> Deliveroo </a></div>');
    expect(detectCompany(doc, 'www.linkedin.com')).toEqual({ name: 'Deliveroo', source: 'site-selector' });
  });

  it('uses the Indeed selector on Indeed hosts only', () => {
    const doc = page('<div data-testid="inlineHeader-companyName"><a>Tesco</a></div>');
    expect(detectCompany(doc, 'uk.indeed.com')?.name).toBe('Tesco');
    expect(detectCompany(doc, 'example.com')).toBeNull();
    expect(detectCompany(doc, 'notindeed.com')).toBeNull();
  });
});
