import type { Detection } from '../shared/types';
import { companyFromAtsUrl } from './atsUrl';
import { companyFromJsonLd } from './jsonLd';
import { companyFromSiteSelectors } from './sites';

/**
 * D9, in order: JSON-LD, then per-site rules, then the careers platform's web address.
 * Returns null when none finds a name, and the popup's text box is the last resort.
 */
export function detectCompany(doc: Document, href: string): Detection | null {
  const fromJsonLd = companyFromJsonLd(doc);
  if (fromJsonLd) return { name: fromJsonLd, source: 'json-ld' };

  const fromSite = companyFromSiteSelectors(doc, hostnameOf(href));
  if (fromSite) return { name: fromSite, source: 'site-selector' };

  const fromUrl = companyFromAtsUrl(href);
  if (fromUrl) return { name: fromUrl, source: 'url' };

  return null;
}

function hostnameOf(href: string): string {
  try {
    return new URL(href).hostname;
  } catch {
    return '';
  }
}
