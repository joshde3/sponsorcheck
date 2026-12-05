import { DISCLAIMER } from '../shared/config';
import type { CheckResult } from '../shared/types';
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

const STYLE = `
  :host { all: initial; }
  .box { position: fixed; right: 16px; bottom: 16px; z-index: 2147483647; max-width: 320px;
         font: 13px/1.4 system-ui, sans-serif; color: #1f2328; background: #fff;
         border: 1px solid #d0d7de; border-left-width: 6px; border-radius: 8px;
         box-shadow: 0 4px 12px rgba(0,0,0,.15); padding: 10px 28px 10px 12px; }
  .yes { border-left-color: #1a7f37; } .maybe { border-left-color: #9a6700; }
  .no { border-left-color: #b42318; } .error, .pending { border-left-color: #6e7781; }
  .headline { font-weight: 600; }
  .muted { color: #57606a; font-size: 12px; margin-top: 4px; }
  ul { margin: 4px 0 0; padding-left: 18px; }
  button { position: absolute; top: 4px; right: 6px; border: 0; background: none;
           font-size: 16px; cursor: pointer; color: #57606a; }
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
  if (!result.ok) {
    render(doc, 'error', [el(doc, 'div', 'headline', 'Sponsor Check'), el(doc, 'div', 'muted', result.error)]);
    return;
  }
  const r = result.response;
  const v = verdictFor(r);
  const parts = [el(doc, 'div', 'headline', v.headline), el(doc, 'div', '', v.detail)];

  if (r.outcome === 'POSSIBLE_MATCHES') {
    const list = el(doc, 'ul', '');
    for (const m of r.matches.slice(0, 3)) list.appendChild(el(doc, 'li', '', m.legalName));
    parts.push(list);
  }
  parts.push(el(doc, 'div', 'muted', `Job post shows "${company}". Register as of ${formatDate(r.dataAsOf)}.`));
  parts.push(el(doc, 'div', 'muted', DISCLAIMER));
  render(doc, v.tone, parts);
}

export function removeBadge(doc: Document): void {
  doc.getElementById(HOST_ID)?.remove();
}

function render(doc: Document, tone: string, parts: HTMLElement[]): void {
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
