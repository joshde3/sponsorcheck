import type { Detection } from '../shared/types';
import { companyFromJsonLd } from './jsonLd';
import { companyFromSiteSelectors } from './sites';

/** D9: JSON-LD first, then site selectors. Returns null when neither finds a name (the popup's text box is tier 3). */
export function detectCompany(doc: Document, hostname: string): Detection | null {
  const fromJsonLd = companyFromJsonLd(doc);
  if (fromJsonLd) return { name: fromJsonLd, source: 'json-ld' };

  const fromSite = companyFromSiteSelectors(doc, hostname);
  if (fromSite) return { name: fromSite, source: 'site-selector' };

  return null;
}
