import { detectCompany } from '../detect/detectCompany';
import type { CheckResult, Detection, Message } from '../shared/types';
import { removeBadge, showPending, showResult } from './badge';

/**
 * Runs on LinkedIn and Indeed job pages (manifest content_scripts), and on any other page when the
 * user opens the popup there (injected through activeTab, D8). It reads only the page in front of
 * the user, only while it is open: no background fetching of job sites.
 *
 * LinkedIn is a single-page app: picking another job changes the URL and the DOM without a page
 * load. A MutationObserver re-runs detection after the page settles, and we only call the API
 * when the detected name actually changes.
 */
declare global {
  interface Window {
    __sponsorCheckLoaded?: boolean;
  }
}

if (!window.__sponsorCheckLoaded) {
  window.__sponsorCheckLoaded = true;
  start();
}

function start(): void {
  let current: Detection | null = null;
  let timer: ReturnType<typeof setTimeout> | undefined;

  const run = () => {
    const found = detectCompany(document, location.href);
    // Re-check when either the company or the job's country changes (LinkedIn swaps jobs in place).
    if (found?.name === current?.name && found?.country === current?.country) return;
    current = found;
    // Visible in the job page's DevTools console, to see what detection found.
    console.debug('[Sponsor Check] company:', found ? `${found.name} (${found.source}), country: ${found.country ?? 'unknown'}` : 'none found');
    if (!found) {
      removeBadge(document);
      return;
    }
    showPending(document, found.name);
    const message: Message = { type: 'check', name: found.name, country: found.country };
    chrome.runtime.sendMessage(message).then((result: CheckResult) => {
      // Ignore a late answer for a job the user has already moved away from.
      if (current === found) showResult(document, found.name, result);
    });
  };

  // Debounced: LinkedIn mutates the DOM hundreds of times while loading one job.
  new MutationObserver(() => {
    clearTimeout(timer);
    timer = setTimeout(run, 500);
  }).observe(document.documentElement, { childList: true, subtree: true });

  // The popup asks what we found, to pre-fill its text box.
  chrome.runtime.onMessage.addListener((message: Message, _sender, sendResponse) => {
    if (message.type !== 'get-detection') return false;
    sendResponse(detectCompany(document, location.href));
    return false;
  });

  run();
}
