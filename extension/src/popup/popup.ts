import { DISCLAIMER } from '../shared/config';
import { PICKER_COUNTRIES, countryName } from '../shared/countries';
import type { CheckResult, Detection, DetectionSource, Message } from '../shared/types';
import { formatDate, verdictFor } from '../shared/wording';

/**
 * The popup is the last tier of detection (D9) and the way to check a company on any careers page (D8).
 *
 * Opening the popup is a user gesture, so Chrome grants activeTab: temporary access to this one tab.
 * If our content script isn't there (a page outside our host list), we inject it now, read what it
 * found and pre-fill the form. No "all websites" permission is needed for that.
 *
 * The country is part of the question (D29): we check the register of the country the job is in,
 * and the user can change it when the page didn't say or we guessed wrong.
 */
const form = document.getElementById('form') as HTMLFormElement;
const input = document.getElementById('name') as HTMLInputElement;
const countrySelect = document.getElementById('country') as HTMLSelectElement;
const source = document.getElementById('source')!;
const countrySource = document.getElementById('country-source')!;
const result = document.getElementById('result')!;
document.getElementById('disclaimer')!.textContent = DISCLAIMER;

const SOURCE_LABELS: Record<DetectionSource, string> = {
  'json-ld': 'Found in the job post data.',
  'site-selector': 'Found on this page.',
  url: "Guessed from the careers site's web address, which may be a short name.",
};

fillCountries(null);

form.addEventListener('submit', (event) => {
  event.preventDefault();
  void check(input.value.trim(), countrySelect.value || null);
});

void prefill();

function fillCountries(detected: string | null): void {
  const codes = detected && !PICKER_COUNTRIES.includes(detected) ? [detected, ...PICKER_COUNTRIES] : PICKER_COUNTRIES;
  const choose = new Option('Choose a country…', '');
  countrySelect.replaceChildren(choose, ...codes.map((code) => new Option(countryName(code), code)));
  countrySelect.value = detected ?? '';
}

async function prefill(): Promise<void> {
  const detection = await detectInActiveTab();
  if (!detection) {
    source.textContent = 'No company found on this page. Type its name.';
    input.focus();
    return;
  }
  input.value = detection.name;
  source.textContent = `${SOURCE_LABELS[detection.source]} Edit it if it's wrong.`;
  fillCountries(detection.country);
  countrySource.textContent = detection.country
    ? `From the job's location${detection.countrySource === 'job-data' ? ' in the job post data' : ' on the page'}. Change it if it's wrong.`
    : "The page doesn't say which country the job is in. Pick one.";
  if (detection.country) await check(detection.name, detection.country);
  else countrySelect.focus();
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

async function check(name: string, country: string | null): Promise<void> {
  if (!name) return;
  result.replaceChildren(text('p', 'muted', `Checking ${name}…`));
  const message: Message = { type: 'check', name, country };
  renderResult((await chrome.runtime.sendMessage(message)) as CheckResult);
}

function renderResult(r: CheckResult): void {
  const v = verdictFor(r);
  const box = text('div', `verdict ${v.tone}`);
  box.append(text('div', 'headline', v.headline));

  if (r.status === 'answer') {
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
  } else {
    box.append(text('div', '', v.detail));
    if (v.link) {
      const a = text('a', '', v.link.text) as HTMLAnchorElement;
      a.href = v.link.href;
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
      box.append(a);
    }
  }
  result.replaceChildren(box);
}

/** textContent only: API data never goes through innerHTML. */
function text(tag: string, className: string, content = ''): HTMLElement {
  const node = document.createElement(tag);
  node.className = className;
  node.textContent = content;
  return node;
}
