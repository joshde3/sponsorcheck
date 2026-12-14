import { DISCLAIMER } from '../shared/config';
import { PICKER_COUNTRIES, countryName } from '../shared/countries';
import type { CheckResult, Detection, DetectionSource, Message } from '../shared/types';
import type { PostingSignal } from '../detect/posting';
import { formatDate, matchTypeLabel, permitsText, postingLine, verdictFor } from '../shared/wording';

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
  pagePosting = detection?.posting ?? null;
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

/** What the open job post says about sponsorship (D33), shown with every answer for this tab. */
let pagePosting: PostingSignal | null = null;

async function check(name: string, country: string | null): Promise<void> {
  if (!name) return;
  const pending = text('div', 'verdict pending');
  pending.append(text('p', 'label', 'Checking'), text('p', 'headline', `${name}…`));
  result.replaceChildren(pending);
  const message: Message = { type: 'check', name, country, posting: pagePosting };
  renderResult((await chrome.runtime.sendMessage(message)) as CheckResult, pagePosting);
}

function renderResult(r: CheckResult, posting: PostingSignal | null): void {
  const v = verdictFor(r, posting);
  const box = text('div', `verdict ${v.tone}`);
  box.append(text('p', 'label', v.label), text('p', 'headline', v.headline));

  if (r.status === 'answer') {
    // Show every candidate with its routes, so the user can pick the right one on POSSIBLE_MATCHES.
    if (r.response.matches.length > 0) {
      const list = text('ul', 'matches');
      for (const m of r.response.matches) {
        const item = text('li', 'match');
        const head = text('div', 'match-name', m.legalName);
        head.append(text('span', 'match-score', matchTypeLabel(m.matchType, m.score)));
        item.append(head);
        if (m.town) item.append(text('div', 'match-town', m.town));
        if (m.permitsIssued != null) item.append(text('div', 'match-town', `${permitsText(m.permitsIssued)} in the last 12 months`));
        const routes = text('ul', 'routes');
        for (const route of m.routes) routes.append(text('li', '', `${route.route}: ${route.rating}`));
        if (m.routes.length > 0) item.append(routes);
        list.append(item);
      }
      box.append(list);
    }
    if (r.response.outcome === 'NO_MATCH') box.append(text('p', 'detail', v.detail));
    box.append(text('p', 'asof', `Data as of ${formatDate(r.response.dataAsOf)}`));
  } else {
    if (v.detail) box.append(text('p', 'detail', v.detail));
    if (v.link) {
      const a = text('a', '', v.link.text) as HTMLAnchorElement;
      a.href = v.link.href;
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
      const p = text('p', 'detail');
      p.append(a);
      box.append(p);
    }
  }
  if (posting) {
    const line = postingLine(posting);
    const block = text('div', `posting ${posting.stance}`);
    block.append(text('p', 'posting-lead', line.lead), text('p', 'posting-quote', line.quote));
    box.append(block);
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
