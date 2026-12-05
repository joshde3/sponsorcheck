import { describe, expect, it } from 'vitest';
import { CheckCache, TTL_MS, cacheKey, type KeyValueStore } from '../src/background/cache';
import type { CheckResponse } from '../src/shared/types';

/** In-memory stand-in for chrome.storage.local. */
function fakeStore(): KeyValueStore & { data: Record<string, unknown> } {
  const data: Record<string, unknown> = {};
  return {
    data,
    get: async (key) => (key in data ? { [key]: data[key] } : {}),
    set: async (items) => void Object.assign(data, items),
    remove: async (keys) => keys.forEach((k) => delete data[k]),
  };
}

const answer: CheckResponse = { country: 'GB', query: 'Monzo', outcome: 'NO_MATCH', dataAsOf: '2026-11-19', matches: [] };

describe('CheckCache', () => {
  it('ignores case and extra spaces in the key', () => {
    expect(cacheKey('gb', '  Monzo   Bank ')).toBe(cacheKey('GB', 'monzo bank'));
  });

  it('returns an answer for 24 hours, then forgets it', async () => {
    let now = 1_000;
    const cache = new CheckCache(fakeStore(), () => now);
    await cache.put('GB', 'Monzo', answer);

    now += TTL_MS - 1;
    expect(await cache.get('GB', 'monzo')).toEqual(answer);
    now += 1;
    expect(await cache.get('GB', 'monzo')).toBeNull();
  });

  it('prune deletes only expired check entries', async () => {
    let now = 0;
    const store = fakeStore();
    const cache = new CheckCache(store, () => now);
    await cache.put('GB', 'old', answer);
    now = TTL_MS;
    await cache.put('GB', 'new', answer);
    store.data['installId'] = 'keep-me';

    await cache.prune(store.data);
    expect(Object.keys(store.data).sort()).toEqual([cacheKey('GB', 'new'), 'installId']);
  });
});
