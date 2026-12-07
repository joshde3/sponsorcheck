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
// Taking over from an earlier copy of this script (D30). Chrome can leave one in the tab:
//  - the popup injects us on a page where we already run, or
//  - the extension was reloaded or updated. The old copy is cut off from the extension
//    ("orphaned") but keeps running, and it shares the window with the new copy.
// A window flag such as `if (window.loaded) return` would make the new copy exit, leaving only the
// orphan, which can't answer the popup. Instead, the new copy tells any old one to stop, then starts.
const STOP_EVENT = 'sponsor-check:stop';
document.dispatchEvent(new CustomEvent(STOP_EVENT));
start();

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
    const message: Message = { type: 'check', name: found.name, country: found.country, posting: found.posting };
    chrome.runtime.sendMessage(message).then((result: CheckResult) => {
      // Ignore a late answer for a job the user has already moved away from.
      if (current === found) showResult(document, found.name, result, found.posting);
    });
  };

  // Debounced: LinkedIn mutates the DOM hundreds of times while loading one job.
  const observer = new MutationObserver(() => {
    clearTimeout(timer);
    timer = setTimeout(run, 500);
  });
  observer.observe(document.documentElement, { childList: true, subtree: true });

  // The popup asks what we found, to pre-fill its form.
  const onMessage = (message: Message, _sender: chrome.runtime.MessageSender, sendResponse: (d: Detection | null) => void) => {
    if (message.type !== 'get-detection') return false;
    sendResponse(detectCompany(document, location.href));
    return false;
  };
  chrome.runtime.onMessage.addListener(onMessage);

  // Registered after our own STOP_EVENT was sent, so only a later copy stops this one.
  document.addEventListener(
    STOP_EVENT,
    () => {
      observer.disconnect();
      clearTimeout(timer);
      current = null;
      try {
        chrome.runtime.onMessage.removeListener(onMessage);
      } catch {
        // An orphaned copy can't reach chrome.runtime any more; there is nothing to remove.
      }
    },
    { once: true },
  );

  run();
}
