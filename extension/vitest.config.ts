import { defineConfig } from 'vitest/config';

export default defineConfig({
  // Same build-time constant as build.mjs, so modules that import config.ts load in tests.
  define: { __API_BASE__: JSON.stringify('http://test') },
  test: { environment: 'jsdom' },
});
