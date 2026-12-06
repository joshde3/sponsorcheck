import { describe, expect, it, vi } from 'vitest';

/**
 * The popup injects content.js again on pages where an older copy may still run (after an
 * extension reload, that copy is orphaned and can't answer). The new copy must take over (D30).
 */
describe('content script injected twice', () => {
  it('stops the old copy and answers with the new one', async () => {
    const listeners = new Set<unknown>();
    vi.stubGlobal('chrome', {
      runtime: {
        onMessage: {
          addListener: (fn: unknown) => listeners.add(fn),
          removeListener: (fn: unknown) => listeners.delete(fn),
        },
        sendMessage: () => new Promise(() => {}), // never answers; we only test the wiring
      },
    });

    await import('../src/content/content');
    expect(listeners.size).toBe(1);
    const first = [...listeners][0];

    vi.resetModules();
    await import('../src/content/content');
    expect(listeners.size).toBe(1);
    expect([...listeners][0]).not.toBe(first);

    vi.unstubAllGlobals();
  });
});
