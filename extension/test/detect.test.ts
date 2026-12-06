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
    expect(detectCompany(doc, 'https://uk.indeed.com/viewjob?jk=1')).toMatchObject({ name: 'From JSON-LD', source: 'json-ld' });
  });

  it('falls back to the LinkedIn selector when there is no JSON-LD', () => {
    const doc = page('<div class="job-details-jobs-unified-top-card__company-name"><a> Deliveroo </a></div>');
    expect(detectCompany(doc, 'https://www.linkedin.com/jobs/view/1/')).toMatchObject({ name: 'Deliveroo', source: 'site-selector' });
  });

  it('uses the Indeed selector on Indeed hosts only', () => {
    const doc = page('<div data-testid="inlineHeader-companyName"><a>Tesco</a></div>');
    expect(detectCompany(doc, 'https://uk.indeed.com/viewjob?jk=1')?.name).toBe('Tesco');
    expect(detectCompany(doc, 'https://example.com/jobs/1')).toBeNull();
    expect(detectCompany(doc, 'https://notindeed.com/')).toBeNull();
  });
});

describe('LinkedIn without known class names (late-2026 layout)', () => {
  // Shaped like the current job view: generated class names, a logo link with no text,
  // the company link above the job title, and other company links further down the page.
  const layout = `
    <main>
      <div class="a1b2c3">
        <div class="x9y8"><a href="https://www.linkedin.com/company/apple/life/"><img alt=""></a>
          <a href="https://www.linkedin.com/company/apple/life/"> Apple </a></div>
        <h1 class="q7w8">Software Engineer - Java, Spring Boot and Microservices</h1>
      </div>
      <section><h2>People you can reach out to</h2>
        <a href="https://www.linkedin.com/company/infosys/">Infosys</a></section>
    </main>`;

  it('finds the company link next to the job title', () => {
    expect(detectCompany(page(layout), 'https://www.linkedin.com/jobs/view/1/')).toMatchObject({ name: 'Apple', source: 'site-selector' });
  });

  it('falls back to the tab title "<job> | <company> | LinkedIn"', () => {
    const doc = page('<main><h1>Software Engineer</h1></main>');
    doc.title = 'Software Engineer - Java | Apple | LinkedIn';
    expect(detectCompany(doc, 'https://www.linkedin.com/jobs/view/1/')?.name).toBe('Apple');
  });

  it('prefers the job title over earlier hidden h2 headings', () => {
    const doc = page('<header><div><h2 class="sr-only">Notifications</h2><a href="/company/other/">Other Co</a></div></header>' + layout);
    expect(detectCompany(doc, 'https://www.linkedin.com/jobs/view/1/')?.name).toBe('Apple');
  });

  it('ignores two-part titles such as "Feed | LinkedIn"', () => {
    const doc = page('<main></main>');
    doc.title = '(3) Feed | LinkedIn';
    expect(detectCompany(doc, 'https://www.linkedin.com/jobs/view/1/')).toBeNull();
  });
});

