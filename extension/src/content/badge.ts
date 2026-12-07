import { DISCLAIMER } from '../shared/config';
import type { CheckResult } from '../shared/types';
import type { Verdict } from '../shared/wording';
import type { PostingSignal } from '../detect/posting';
import { formatDate, postingLine, verdictFor } from '../shared/wording';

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

// The verdict as a solid colour block with one big word, like the popup (D31), in the page's system
// font: a font file would have to be exposed to every site as a web-accessible resource, which lets
// sites detect the extension.
const STYLE = `
  :host { all: initial; }
  .box { position: fixed; right: 20px; bottom: 20px; z-index: 2147483647; box-sizing: border-box; width: 320px;
         padding: 14px 40px 14px 16px; border-radius: 12px; background: var(--bg); color: var(--fg);
         font: 400 13px/1.45 system-ui, -apple-system, 'Segoe UI', sans-serif;
         box-shadow: 0 2px 4px rgba(17,24,39,.12), 0 12px 32px rgba(17,24,39,.22);
         transition: background-color 200ms ease; }
  .yes { --bg: #0f7a4a; --fg: #ffffff; } .maybe { --bg: #f2b33d; --fg: #1f1300; }
  .no { --bg: #c2362f; --fg: #ffffff; } .none, .pending { --bg: #4b5563; --fg: #ffffff; }
  .label { font-size: 22px; font-weight: 800; line-height: 1.1; letter-spacing: -0.02em; }
  .headline { margin-top: 4px; font-weight: 600; }
  .detail { margin-top: 2px; }
  a { color: inherit; font-weight: 600; text-underline-offset: 2px; }
  ul { margin: 6px 0 0; padding: 0; list-style: none; }
  li { padding: 1px 0; font-weight: 600; }
  .posting { margin-top: 10px; padding-top: 8px; border-top: 1px solid currentColor; border-top-color: color-mix(in srgb, currentColor 35%, transparent); font-weight: 600; }
  .quote { font-weight: 400; font-style: italic; }
  .muted { margin-top: 8px; font-size: 12px; opacity: .9; }
  .muted + .muted { margin-top: 4px; }
  button { position: absolute; top: 8px; right: 8px; width: 26px; height: 26px; display: grid; place-items: center;
           border: 0; border-radius: 6px; background: none; color: inherit; font: 18px/1 system-ui, sans-serif;
           cursor: pointer; opacity: .8; }
  button:hover { background: rgba(255,255,255,.18); opacity: 1; }
  button:focus-visible, a:focus-visible { outline: 2px solid currentColor; outline-offset: 2px; }
  @media (prefers-reduced-motion: reduce) { .box { transition: none; } }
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
  render(doc, 'pending', [el(doc, 'div', 'label', 'Checking'), el(doc, 'div', 'headline', `${company}…`)]);
}

export function showResult(doc: Document, company: string, result: CheckResult, posting: PostingSignal | null = null): void {
  const v = verdictFor(result, posting);
  const parts = [el(doc, 'div', 'label', v.label), el(doc, 'div', 'headline', v.headline)];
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
  if (posting) {
    const line = postingLine(posting);
    const block = el(doc, 'div', 'posting', line.lead);
    block.append(el(doc, 'div', 'quote', line.quote));
    parts.push(block);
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
  box.append(close, ...parts);
  shadow.replaceChildren(style, box);
}
