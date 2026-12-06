// Builds dist/, the folder you load in chrome://extensions ("Load unpacked").
//
//   npm run build                                              -> API at http://localhost:8080
//   SPONSORCHECK_API_BASE=https://api.example.com npm run build -> API at that URL
//
// esbuild bundles each entry point into one plain script. Content scripts can't use ES module
// imports, and Chrome Web Store forbids loading code from a server, so everything ships bundled.
import * as esbuild from 'esbuild';
import { copyFile, mkdir, readFile, rm, writeFile } from 'node:fs/promises';

const apiBase = (process.env.SPONSORCHECK_API_BASE ?? 'http://localhost:8080').replace(/\/+$/, '');
const apiOrigin = new URL(apiBase).origin; // throws on a malformed URL, failing the build early

await rm('dist', { recursive: true, force: true });
await mkdir('dist', { recursive: true });

// manifest.template.json is not named manifest.json on purpose: loading extension/ instead of
// extension/dist then fails with "manifest file is missing" instead of a confusing error.
// The manifest is written here, not copied, so the API URL is set in one place: the service
// worker's fetch target and the host permission that lets it call the API without CORS.
const manifest = JSON.parse(await readFile('manifest.template.json', 'utf8'));
manifest.host_permissions = [`${apiOrigin}/*`];
await writeFile('dist/manifest.json', JSON.stringify(manifest, null, 2));

await copyFile('src/popup/popup.html', 'dist/popup.html');
await copyFile('src/popup/popup.css', 'dist/popup.css');
// Public Sans (OFL), bundled so the popup never fetches a font from the web (D31).
await mkdir('dist/fonts', { recursive: true });
const font = 'node_modules/@fontsource-variable/public-sans/files/public-sans-latin-wght-normal.woff2';
await copyFile(font, 'dist/fonts/public-sans.woff2').catch((e) => {
  // Most likely after a pull that added a dependency: dist/ would be left half-built (no JS).
  throw new Error(`Missing ${font}. Run "npm install" first, then build again.`, { cause: e });
});
await copyFile('node_modules/@fontsource-variable/public-sans/LICENSE', 'dist/fonts/OFL.txt'); // the OFL asks for its text alongside the font

const options = {
  entryPoints: {
    background: 'src/background/serviceWorker.ts',
    content: 'src/content/content.ts',
    popup: 'src/popup/popup.ts',
  },
  outdir: 'dist',
  bundle: true,
  format: 'iife',
  target: 'chrome120',
  sourcemap: 'linked',
  define: { __API_BASE__: JSON.stringify(apiBase) },
  logLevel: 'info',
};

if (process.argv.includes('--watch')) {
  await (await esbuild.context(options)).watch();
} else {
  await esbuild.build(options);
}
