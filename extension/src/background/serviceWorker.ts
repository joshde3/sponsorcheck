import { API_BASE } from '../shared/config';
import type { PostingSignal } from '../detect/posting';
import type { CheckResult, Message } from '../shared/types';
import { fetchCheck } from './api';
import { CheckCache } from './cache';
import { checkCompany } from './check';

/**
 * The only part of the extension that talks to our API.
 *
 * Why here and not in the content script: since Chrome 85 a content script's fetch counts as coming
 * from the job site's origin, so it would need CORS headers for linkedin.com on our API. The service
 * worker's requests to a host listed in host_permissions are exempt from CORS. It is also one place
 * for the cache, so the popup and every tab share it.
 */
const cache = new CheckCache(chrome.storage.local);

chrome.runtime.onStartup.addListener(async () => {
  await cache.prune(await chrome.storage.local.get(null));
});

chrome.runtime.onMessage.addListener((message: Message, sender, sendResponse) => {
  if (message.type !== 'check') return false;
  checkCompany(message.country, message.name, {
    cached: (country, name) => cache.get(country, name),
    store: (country, name, response) => cache.put(country, name, response),
    fetch: (country, name) => fetchCheck(API_BASE, country, name),
  }).then((result) => {
    if (sender.tab?.id !== undefined) setToolbarBadge(sender.tab.id, result, message.posting ?? null);
    sendResponse(result);
  });
  return true; // keeps the channel open for the async sendResponse
});

/** A small mark on the toolbar icon, per tab, so the answer is visible even if the page hides our badge. */
function setToolbarBadge(tabId: number, result: CheckResult, posting: PostingSignal | null): void {
  const [text, color] = toolbarMark(result, posting);
  chrome.action.setBadgeText({ tabId, text });
  chrome.action.setBadgeBackgroundColor({ tabId, color });
}

function toolbarMark(result: CheckResult, posting: PostingSignal | null): [string, string] {
  switch (result.status) {
    case 'answer':
      return result.response.outcome === 'MATCH' ? ['✓', '#1a7f37'] : result.response.outcome === 'POSSIBLE_MATCHES' ? ['?', '#9a6700'] : ['✗', '#b42318'];
    case 'no-register':
      // No register to check: the job post's own words decide the colour (D36), as on the badge.
      if (posting?.stance === 'offers') return ['✓', '#1a7f37'];
      if (posting?.stance === 'no-sponsorship') return ['✗', '#b42318'];
      return ['–', '#6e7781'];
    case 'unknown-country':
      return ['?', '#6e7781'];
    case 'error':
      return ['!', '#6e7781'];
  }
}
