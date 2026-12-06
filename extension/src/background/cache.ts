import type { CheckResponse } from '../shared/types';

/**
 * 24-hour cache of API answers in chrome.storage.local.
 *
 * Why: the register changes at most daily, LinkedIn re-renders the same job many times while you
 * scroll, and (from weekend 5) cached answers won't count against the free quota (D12).
 * Why storage.local and not a Map in the service worker: MV3 service workers are stopped after
 * about 30 seconds idle, which would empty an in-memory cache.
 */
export const TTL_MS = 24 * 60 * 60 * 1000;
const PREFIX = 'check:';
// Bump when the API's answers change meaning, so old cached answers are ignored (v2: brand matches, D32;
// v3: brand matches across towns).
// Old entries still start with PREFIX, so prune() removes them once they expire.
const VERSION = 'v3:';

interface Entry {
  storedAt: number;
  response: CheckResponse;
}

/** Same company typed with different case or spacing shares one entry. The server does the real normalising. */
export function cacheKey(country: string, name: string): string {
  return `${PREFIX}${VERSION}${country.toUpperCase()}:${name.trim().replace(/\s+/g, ' ').toLowerCase()}`;
}

export function isFresh(entry: Entry, now: number): boolean {
  return now - entry.storedAt < TTL_MS;
}

/** The storage parts we use, so tests can pass a fake instead of the real chrome.storage. */
export interface KeyValueStore {
  get(key: string): Promise<Record<string, unknown>>;
  set(items: Record<string, unknown>): Promise<void>;
  remove(keys: string[]): Promise<void>;
}

export class CheckCache {
  constructor(private readonly store: KeyValueStore, private readonly now: () => number = Date.now) {}

  async get(country: string, name: string): Promise<CheckResponse | null> {
    const key = cacheKey(country, name);
    const entry = (await this.store.get(key))[key] as Entry | undefined;
    return entry && isFresh(entry, this.now()) ? entry.response : null;
  }

  async put(country: string, name: string, response: CheckResponse): Promise<void> {
    const entry: Entry = { storedAt: this.now(), response };
    await this.store.set({ [cacheKey(country, name)]: entry });
  }

  /** Deletes expired entries so storage doesn't grow forever. Called when the browser starts. */
  async prune(all: Record<string, unknown>): Promise<void> {
    const expired = Object.entries(all)
      .filter(([key, value]) => key.startsWith(PREFIX) && !isFresh(value as Entry, this.now()))
      .map(([key]) => key);
    if (expired.length) await this.store.remove(expired);
  }
}
