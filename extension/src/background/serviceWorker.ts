import { API_BASE } from '../shared/config';
import type { CheckResult, Message } from '../shared/types';
import { fetchCheck } from './api';
import { CheckCache } from './cache';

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
  check(message.country, message.name).then((result) => {
    if (sender.tab?.id !== undefined) setToolbarBadge(sender.tab.id, result);
    sendResponse(result);
  });
  return true; // keeps the channel open for the async sendResponse
});

async function check(country: string, name: string): Promise<CheckResult> {
  const cached = await cache.get(country, name);
  if (cached) return { ok: true, response: cached };

  const result = await fetchCheck(API_BASE, country, name);
  if (result.ok) await cache.put(country, name, result.response);
  return result;
}

/** A small mark on the toolbar icon, per tab, so the answer is visible even if the page hides our badge. */
function setToolbarBadge(tabId: number, result: CheckResult): void {
  const outcome = result.ok ? result.response.outcome : null;
  const [text, color] =
    outcome === 'MATCH' ? ['✓', '#1a7f37'] : outcome === 'POSSIBLE_MATCHES' ? ['?', '#9a6700'] : outcome === 'NO_MATCH' ? ['✗', '#b42318'] : ['!', '#6e7781'];
  chrome.action.setBadgeText({ tabId, text });
  chrome.action.setBadgeBackgroundColor({ tabId, color });
}
