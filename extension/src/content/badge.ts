import { DISCLAIMER } from '../shared/config';
import type { CheckResult } from '../shared/types';
import { stamp } from '../shared/stamp';
import type { Verdict } from '../shared/wording';
import { formatDate, verdictFor } from '../shared/wording';

/**
 * The on-page badge: a small fixed box in the bottom-right corner, inside a shadow root.
 *
 * Shadow DOM: the job site's CSS can't restyle our badge, and our CSS can't leak into the site.
 * Fixed corner instead of next to the company name: it works the same on every site, including
 * pages where the name came from JSON-LD and there is no element to attach to, and it survives
 * LinkedIn re-rendering the job card. The cost is that it's less obviously tied to the name.
 *
 * Everything from the API is set with textContent, never innerHTML, so a company name like
 * "<img onerror=...>" can't run script inside the job site.
 */
const HOST_ID = 'sponsor-check-badge';

// Same palette and stamp as the popup (D31), in the page's system font: a font file would have to be
// exposed to every site as a web-accessible resource, which lets sites detect the extension.
const STYLE = `
  :host { all: initial; }
  .box { position: fixed; right: 20px; bottom: 20px; z-index: 2147483647; box-sizing: border-box;
         width: 340px; display: grid; grid-template-columns: 34px 1fr; column-gap: 12px;
         padding: 14px 40px 14px 14px; border-radius: 10px; border: 1px solid #dcdfe5;
         background: #fbfbf8; color: #16233f; font: 400 13px/1.45 system-ui, -apple-system, 'Segoe UI', sans-serif;
         box-shadow: 0 1px 2px rgba(22,35,63,.08), 0 10px 28px rgba(22,35,63,.16); }
  .box > :not(.stamp) { grid-column: 2; }
  .yes { --tone: #1d6b45; } .maybe { --tone: #8c5b00; } .no { --tone: #a12f2b; }
  .none, .pending { --tone: #586174; }
  .stamp { grid-row: 1 / span 2; width: 34px; height: 34px; color: var(--tone); fill: none; stroke: currentColor;
           stroke-width: 1.6; stroke-linecap: round; stroke-linejoin: round; transform: rotate(-8deg); }
  .box:not(.pending) .stamp { animation: land 220ms cubic-bezier(.2,.9,.3,1.3) both; }
  @keyframes land { from { transform: rotate(-14deg) scale(1.25); opacity: 0; } }
  .stamp-spin { transform-origin: 12px 12px; animation: spin 900ms linear infinite; }
  @keyframes spin { to { transform: rotate(360deg); } }
  .headline { margin-top: 1px; font-size: 14px; font-weight: 650; line-height: 1.3; color: var(--tone); }
  .detail { margin-top: 2px; }
  a { color: #16233f; font-weight: 600; text-underline-offset: 2px; }
  ul { margin: 6px 0 0; padding: 0; list-style: none; }
  li { padding: 2px 0; font-weight: 600; }
  .muted { margin-top: 8px; color: #4d5870; font-size: 12px; }
  .muted + .muted { margin-top: 4px; }
  button { position: absolute; top: 8px; right: 8px; width: 26px; height: 26px; display: grid; place-items: center;
           border: 0; border-radius: 6px; background: none; color: #4d5870; font: 18px/1 system-ui, sans-serif; cursor: pointer; }
  button:hover { background: rgba(22,35,63,.07); color: #16233f; }
  button:focus-visible, a:focus-visible { outline: 2px solid #2f5bd3; outline-offset: 2px; }
  @media (prefers-reduced-motion: reduce) { .stamp, .stamp-spin { animation: none !important; } }
`;

function root(doc: Document): ShadowRoot {
  let host = doc.getElementById(HOST_ID);
  if (!host) {
    host = doc.createElement('div');
    host.id = HOST_ID;
    host.attachShadow({ mode: 'open' });
    doc.documentElement.appendChild(host);
  }
  return host.shadowRoot!;
}

function el(doc: Document, tag: string, className: string, text = ''): HTMLElement {
  const node = doc.createElement(tag);
  node.className = className;
  node.textContent = text;
  return node;
}

export function showPending(doc: Document, company: string): void {
  render(doc, 'pending', [el(doc, 'div', 'headline', `Checking ${company}…`)]);
}

export function showResult(doc: Document, company: string, result: CheckResult): void {
  const v = verdictFor(result);
  const parts = [el(doc, 'div', 'headline', v.headline)];
  if (v.detail) parts.push(el(doc, 'div', 'detail', v.detail));

  if (v.link) {
    const a = el(doc, 'a', '', v.link.text) as HTMLAnchorElement;
    a.href = v.link.href; // a constant from countries.ts, never from the page or the API
    a.target = '_blank';
    a.rel = 'noopener noreferrer';
    parts.push(a);
  }
  if (result.status === 'answer') {
    const r = result.response;
    if (r.outcome === 'POSSIBLE_MATCHES') {
      const list = el(doc, 'ul', '');
      for (const m of r.matches.slice(0, 3)) list.appendChild(el(doc, 'li', '', m.legalName));
      parts.push(list);
    }
    parts.push(el(doc, 'div', 'muted', `Job post shows "${company}". Register as of ${formatDate(r.dataAsOf)}.`));
  }
  if (result.status === 'answer' || result.status === 'no-register') parts.push(el(doc, 'div', 'muted', DISCLAIMER));
  render(doc, v.tone, parts);
}

export function removeBadge(doc: Document): void {
  doc.getElementById(HOST_ID)?.remove();
}

function render(doc: Document, tone: Verdict['tone'] | 'pending', parts: HTMLElement[]): void {
  const shadow = root(doc);
  const style = doc.createElement('style');
  style.textContent = STYLE;
  const box = el(doc, 'div', `box ${tone}`);
  box.setAttribute('role', 'status'); // screen readers announce the result
  const close = el(doc, 'button', '', '×');
  close.setAttribute('aria-label', 'Close Sponsor Check');
  close.addEventListener('click', () => removeBadge(doc));
  box.append(stamp(doc, tone), close, ...parts);
  shadow.replaceChildren(style, box);
}
