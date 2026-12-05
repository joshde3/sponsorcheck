/**
 * Tier 1 of company detection (D9): schema.org JobPosting in JSON-LD.
 *
 * Job sites add this block for Google Jobs, so one parser covers Indeed, LinkedIn's public job pages
 * and most careers platforms (Greenhouse, Lever, Workday). It is data the site publishes on purpose,
 * which makes it far more stable than CSS class names.
 */
export function companyFromJsonLd(doc: Document): string | null {
  for (const script of doc.querySelectorAll('script[type="application/ld+json"]')) {
    let data: unknown;
    try {
      data = JSON.parse(script.textContent ?? '');
    } catch {
      continue; // one broken block must not hide a good one later on the page
    }
    const name = findHiringOrganization(data, 0);
    if (name) return name;
  }
  return null;
}

/** Walks arrays and @graph containers. Depth-limited so a strange page can't make us recurse forever. */
function findHiringOrganization(node: unknown, depth: number): string | null {
  if (depth > 5 || node === null || typeof node !== 'object') return null;

  if (Array.isArray(node)) {
    for (const item of node) {
      const name = findHiringOrganization(item, depth + 1);
      if (name) return name;
    }
    return null;
  }

  const obj = node as Record<string, unknown>;
  if (isJobPosting(obj['@type'])) {
    const org = obj['hiringOrganization'];
    // Usually {"@type":"Organization","name":"Acme Ltd"}, but the spec also allows a plain string.
    const name = typeof org === 'string' ? org : (org as Record<string, unknown> | undefined)?.['name'];
    if (typeof name === 'string' && name.trim()) return cleanName(name);
  }
  return findHiringOrganization(obj['@graph'], depth + 1);
}

function isJobPosting(type: unknown): boolean {
  // "@type" can be a string or an array of types.
  return type === 'JobPosting' || (Array.isArray(type) && type.includes('JobPosting'));
}

/** Collapses whitespace and decodes the HTML entities some sites leave inside JSON (e.g. "&amp;"). */
export function cleanName(raw: string): string {
  const decoded = raw.replace(/&amp;/g, '&').replace(/&#39;|&apos;/g, "'").replace(/&quot;/g, '"');
  return decoded.replace(/\s+/g, ' ').trim();
}
