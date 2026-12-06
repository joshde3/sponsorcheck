# Extension

Chrome extension (Manifest V3, TypeScript). It finds the employer on a job page, asks the API
whether that employer is on the sponsor register, and shows the answer in a small badge.

## Build and load it

```bash
cd extension
npm ci
npm run build            # writes dist/, calling the API at http://localhost:8080
# or: SPONSORCHECK_API_BASE=https://<your-api-host> npm run build
```

You need Node.js 22 or later (`node -v`). Then open `chrome://extensions`, turn on **Developer mode**,
click **Load unpacked** and pick **`extension/dist`**, not `extension/`. `dist/` only exists after a
build, and it isn't in git. After a rebuild, click the reload icon on the extension's card.

Run the backend locally first (see the main README), with one UK import done, so the API has data.

## Try it

- Open a job on LinkedIn or Indeed. A badge appears in the bottom-right corner, and the toolbar
  icon shows ✓ (licensed sponsor), ? (possible matches, or country unknown), ✗ (not found),
  – (no register for the job's country) or ! (error).
- The extension checks the register of the country the job is in (D29). Only the UK is live; a job in
  India, for example, says there is no public sponsor register there. The popup lets you change the country.
- On any other page (a company careers page), click the toolbar icon. The popup looks for the
  company in the page's job data and checks it; or type a name and click **Check this company**.

## How it fits together

| File | Job |
|---|---|
| `src/detect/` | Finds the company name: JSON-LD `JobPosting`, then per-site rules, then the careers platform's web address (D9) |
| `src/content/` | Runs in the job page: detection, re-detection when LinkedIn switches jobs, the badge |
| `src/background/` | Service worker: the only code that calls the API, plus the 24-hour cache |
| `src/popup/` | Manual check, and the way in on pages outside our host list (`activeTab`, D8) |
| `src/shared/` | API types (mirror of `CheckResponse.java`), countries and their registers, badge wording, config |
| `build.mjs` | Bundles each entry with esbuild and writes `dist/manifest.json` with the API host |

## Tests

```bash
npm test          # Vitest + jsdom: detection, cache expiry, API errors, badge wording and escaping
npm run typecheck
```

If a site changes its layout and detection stops working, the selectors to update are all in
`src/detect/sites.ts`.
