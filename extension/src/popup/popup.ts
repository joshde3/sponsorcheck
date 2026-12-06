import { DEFAULT_COUNTRY, DISCLAIMER } from '../shared/config';
import type { CheckResult, Detection, DetectionSource, Message } from '../shared/types';
import { formatDate, verdictFor } from '../shared/wording';

/**
 * The popup is tier 3 of detection (D9) and the way to check a company on any careers page (D8).
 *
 * Opening the popup is a user gesture, so Chrome grants activeTab: temporary access to this one tab.
 * If our content script isn't there (a page outside our host list), we inject it now, read what it
 * found and pre-fill the box. No "all websites" permission is needed for that.
 */
const form = document.getElementById('form') as HTMLFormElement;
const input = document.getElementById('name') as HTMLInputElement;
const source = document.getElementById('source')!;
const result = document.getElementById('result')!;
document.getElementById('disclaimer')!.textContent = DISCLAIMER;

form.addEventListener('submit', (event) => {
  event.preventDefault();
  void check(input.value.trim(), null);
});

const SOURCE_LABELS: Record<DetectionSource, string> = {
  'json-ld': 'Found in the job post data.',
  'site-selector': 'Found on this page.',
  url: "Guessed from the careers site's web address, which may be a short name.",
};

void prefill();

async function prefill(): Promise<void> {
  const detection = await detectInActiveTab();
  if (!detection) {
    source.textContent = 'No company found on this page. Type its name.';
    input.focus();
    return;
  }
  input.value = detection.name;
  await check(detection.name, detection);
}

async function detectInActiveTab(): Promise<Detection | null> {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  if (tab?.id === undefined) return null;
  const ask: Message = { type: 'get-detection' };
  try {
    return (await chrome.tabs.sendMessage(tab.id, ask)) as Detection | null;
  } catch {
    // No content script in this tab yet: inject it using the activeTab grant.
  }
  try {
    await chrome.scripting.executeScript({ target: { tabId: tab.id }, files: ['content.js'] });
    return (await chrome.tabs.sendMessage(tab.id, ask)) as Detection | null;
  } catch {
    return null; // chrome:// pages, the Web Store and PDFs can't be scripted
  }
}

async function check(name: string, detection: Detection | null): Promise<void> {
  if (!name) return;
  source.textContent = detection ? `${SOURCE_LABELS[detection.source]} Edit it if it's wrong.` : '';
  result.replaceChildren(text('p', 'muted', `Checking ${name}…`));
  const message: Message = { type: 'check', name, country: DEFAULT_COUNTRY };
  renderResult((await chrome.runtime.sendMessage(message)) as CheckResult);
}

function renderResult(r: CheckResult): void {
  if (!r.ok) {
    result.replaceChildren(text('p', 'verdict', r.error));
    return;
  }
  const v = verdictFor(r.response);
  const box = text('div', `verdict ${v.tone}`);
  box.append(text('div', 'headline', v.headline));

  // Show every candidate with its routes, so the user can pick the right one on POSSIBLE_MATCHES.
  for (const m of r.response.matches) {
    const item = text('div', 'match');
    const score = m.matchType === 'EXACT' ? 'exact name' : `${Math.round(m.score * 100)}% similar`;
    item.append(text('div', '', `${m.legalName}${m.town ? `, ${m.town}` : ''} (${score})`));
    const routes = text('ul', '');
    for (const route of m.routes) routes.append(text('li', '', `${route.route}: ${route.rating}`));
    item.append(routes);
    box.append(item);
  }
  if (r.response.outcome === 'NO_MATCH') box.append(text('div', '', v.detail));
  box.append(text('div', 'muted', `Register as of ${formatDate(r.response.dataAsOf)}.`));
  result.replaceChildren(box);
}

/** textContent only: API data never goes through innerHTML. */
function text(tag: string, className: string, content = ''): HTMLElement {
  const node = document.createElement(tag);
  node.className = className;
  node.textContent = content;
  return node;
}
