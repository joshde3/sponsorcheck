# DECISIONS.md

One entry per decision: what we chose, why, and what we gave up.
Status: **Accepted**. Plan approved by Joshua on 22 Nov 2026.

---

## D1. Resolve the UK CSV URL through the GOV.UK Content API
- **Decision:** The import job asks `https://www.gov.uk/api/content/government/publications/register-of-licensed-sponsors-workers` for the current CSV attachment instead of hardcoding a file URL.
- **Why:** The file path contains a random media id and the date (`.../media/<id>/SP_-_Worker_and_Temporary_Worker_Web_Register_-_2026-11-19.csv`), so it changes with every update.
- **Trade-off:** One extra HTTP call, and we depend on the Content API's JSON shape (stable and documented).

## D2. Each country's result has its own meaning
- **Decision:** UK and NL say "licensed / recognised sponsor". IE says "issued N employment permits in YEAR (to MONTH)". DE says "no official public list" with an EU Blue Card link.
- **Why:** The Irish data is permit statistics, not a licence register. Calling it "licensed" would be wrong.
- **Trade-off:** The API response and badge need per-country wording instead of one yes/no.

## D3. API and import job share one codebase but run separately
- **Decision:** One Spring Boot project with two entry points (web API, batch import).
- **Why:** The normaliser and schema are shared, so matching at query time is guaranteed to use the same rules as at import time. A crashed import can't take the API down.
- **Trade-off:** Two Railway services (API + cron import) instead of one.

## D4. Validate in memory, then replace a country's rows in one transaction
- **Decision:** The import downloads and parses the whole register, then checks it: the header must match exactly, the row count must be at least a minimum (UK: 50,000), and it must not have dropped more than 20% since the last good import. Only then does one transaction delete that country's old rows and insert the new ones.
- **Why:** Postgres readers keep seeing the old rows until the transaction commits (MVCC), so the API never sees a half-loaded register. If anything fails, it rolls back. A separate staging table (the first idea) adds nothing over this, so it was dropped.
- **Trade-off:** The whole file sits in memory during the import (about 11 MB for the UK, well within the job's memory). Data can be a day or a month stale when a source breaks, so every answer carries `dataAsOf`.
- **Changed:** 27 Nov 2026, replacing "staging table plus atomic swap".

## D5. Hosting and scheduling: Railway Hobby plan ($5/month)
- **Decision:** One Railway project with three parts: an always-on Spring Boot API service, an import service on a Railway Cron Schedule (UTC, runs and exits), and Railway Postgres with `pg_trgm`. (Joshua's choice, 22 Nov 2026, replacing the GCP proposal.)
- **Why:** One dashboard, deploys on git push, no scale-to-zero cold starts. Estimated usage (about $3 API at `-Xmx256m`, about $1–1.50 Postgres, cents for the job) fits the $5 that the subscription includes. Railway cron doesn't auto-disable. GitHub Actions cron was rejected because GitHub disables scheduled workflows after 60 days without repository activity.
- **Trade-off:** A fixed $5 a month even while paused (about $60 a year), versus roughly $0 on GCP's free tier. Serverless sleep stays off: after sleeping, the first request can 502 and then waits for the JVM to start, and the database pool would keep it awake anyway. Railway documents no failure notifications for cron, so D6 still applies. Risk during a pause: an expired card stops the services.
- **Guardrails:** Set a Railway usage limit. Back up the subscription and alias tables (registers can be re-downloaded, paying users' records can't). Fallback if RAM costs grow: move the database to Neon's free tier.

## D6. Dead-man's-switch alerting (healthchecks.io)
- **Decision:** The job pings healthchecks.io only after a successful, validated import. No ping in the expected window means an email.
- **Why:** This catches every kind of failure (crash, format change, scheduler stopped) with one mechanism and no code that has to run correctly when everything else is broken.

## D7. Matching: normalise, then exact, then trigram
- **Decision:** Normalise (NFKD, lower-case, `&`→`and`, punctuation, per-country legal suffixes, "t/a" split). Look up an exact match on the normalised name (B-tree index), and only if there is none, Postgres `pg_trgm` similarity using the `%` operator (GIN index). The score is pg_trgm's `similarity()`, used as is.
- **Why:** Explainable, indexable, handles typos and suffix noise, and runs inside the database we already have. pg_trgm builds trigrams per word, so word order doesn't change the score (`similarity('acme foods', 'foods acme') = 1`).
- **Rejected:** Plain Levenshtein (no index, bad with reordered words). Embeddings (opaque, extra hosting, overkill).
- **Guardrail:** If the top two candidates score within 0.05, answer "several possible matches" (see D22).
- **Changed:** 5 Dec 2026. Dropped the planned Java "token-set" re-scoring, because pg_trgm already ignores word order and a second score would be one more thing to explain and tune. Deferred the curated alias table until real misses show which aliases are needed; an empty table adds a query and nothing else.

## D8. Extension permissions: fixed job-site hosts plus `activeTab`
- **Decision:** The content script runs only on LinkedIn and Indeed (Glassdoor and Seek come in weekend 4), and `host_permissions` lists only our API. Careers pages use `activeTab` via the popup's "Check this company". Permissions: `storage`, `activeTab`, `scripting`.
- **Why:** Chrome Web Store minimum-permission policy, and avoids the "all websites" install warning.
- **Trade-off:** On careers pages the user has to click once. No automatic badge there.
- **Detail (5 Dec 2026):** The LinkedIn match is the whole site (`www.linkedin.com/*`), not just `/jobs/*`, because LinkedIn moves from the feed to a job without a page load, and Chrome only injects content scripts on real page loads. The job sites don't need `host_permissions`: a content script's `matches` is enough to run there, and gives the same install warning. Adding a site in an update makes Chrome disable the extension until the user accepts the new warning, so every site should be in the manifest before the store launch.

## D9. Company detection: JSON-LD first, then per-site selectors, then manual
- **Why:** schema.org `JobPosting.hiringOrganization.name` is on many job pages and careers platforms, so one parser covers many sites. Site selectors break when sites redesign, so they are the second choice.
- **Changed (6 Dec 2026):** On the first real test, logged-in LinkedIn had no JSON-LD and none of the class-name selectors matched, because its current layout uses generated class names that change with each release. LinkedIn now also tries two rules that don't depend on class names: the `/company/...` link closest to the job title heading, then the tab title (`<job> | <company> | LinkedIn`). Lesson: prefer what the page means (links, headings, titles) over how it is styled.
- **Changed (6 Dec 2026), careers sites:** A Target job on Workday gave "No company found": no JSON-LD in the page, and it isn't a site we have rules for. Most employers' careers pages run on a handful of applicant tracking systems, and each puts the employer's account id in the URL. So the last automatic step reads it from the address (`src/detect/atsUrl.ts`):

  | Platform | Signal | Example |
  |---|---|---|
  | Workday | first part of the host name | `target.wd5.myworkdayjobs.com` → target |
  | Workday (other domain) | path after `/recruiting/` | `wd3.myworkdaysite.com/recruiting/wellsfargo/...` → wellsfargo |
  | Greenhouse | first path segment, or `?for=` on the embedded form | `boards.greenhouse.io/monzo/jobs/1` → monzo |
  | Lever | first path segment | `jobs.lever.co/deliveroo-hop/...` → deliveroo hop |
  | Ashby | first path segment | `jobs.ashbyhq.com/synthesia/...` |
  | SmartRecruiters | first path segment, CamelCase split | `jobs.smartrecruiters.com/BoschGroup/...` → Bosch Group |
  | Workable | first path segment | `apply.workable.com/marks_and_spencer/...` → marks and spencer |

  **Why last:** the id is a short name the employer picked ("target", "wellsfargo"), not its legal name, so JSON-LD and page rules win when they find something. The popup says the name was guessed from the web address, so the user knows to check it. **Why the URL at all:** URL formats are part of each platform's public links, so they change far less often than page markup. **Not changed:** these sites still use the popup (`activeTab`, D8). Adding them to the content script would show the badge automatically, but every careers platform would then appear in the install warning.

## D10. Payments: Paddle (still to confirm when applying)
- **Decision (proposed):** Paddle as merchant of record.
- **Why:** Accepts sellers based in India and handles global VAT/GST. Lemon Squeezy has stopped normal signups (it points to Stripe Managed Payments). Stripe Managed Payments is reported as not available to India-based businesses (to be confirmed).
- **Trade-off:** Paddle reviews the product and website before going live, and has no built-in licence keys, so we make our own.

## D11. Licensing is checked on the server only
- **Decision:** Paddle webhook (signature verified) updates subscription status. Our API issues a licence key, shown on the checkout success page. The extension sends the key and the API checks it.
- **Why:** Anything inside the extension can be edited by the user, so it can't be trusted.

## D12. Free quota per random install id
- **Decision:** 10 UK checks/day per install id, counted in Postgres. Cached results don't count.
- **Why:** Simple and collects no personal data.
- **Trade-off:** Reinstalling resets it. Accepted: it's a nudge, not DRM.

## D13. Monorepo: `/backend` and `/extension` in one repository
- **Decision:** One repo, two top-level folders.
- **Why:** The API contract and the extension that calls it change together, so one PR can update both. One place for DECISIONS.md and CI.
- **Trade-off:** CI must only build what changed (path filters), or every PR builds both.

## D14. Build tool: Gradle with the Kotlin DSL, plus the Gradle wrapper
- **Decision:** `backend/` uses Gradle (`build.gradle.kts`) and commits the wrapper (`gradlew`), so anyone builds with the same Gradle version without installing it.
- **Why:** Shorter build files than Maven, fast incremental builds, and type-checked build scripts with IDE completion. Railway detects Gradle projects automatically.
- **Trade-off:** Maven is more common in enterprise jobs and more declarative. Gradle builds can become "clever" code, so the rule is: plain dependency lists, no custom tasks unless DECISIONS.md explains them.

## D15. Stack versions: Java 21 LTS, Spring Boot 4.2, Postgres 17
- **Why:** Java 21 is the current long-term-support release that Railway and Docker images support well. Spring Boot 4.2 is the latest stable line (Nov 2026), so it gets the longest support while the project is paused.
- **Trade-off:** Spring Boot 4 split the auto-configuration into smaller modules, so some older tutorials (Boot 3) show different starter names.

## D16. Database schema is owned by Flyway migrations
- **Decision:** Every schema change is a numbered SQL file in `backend/src/main/resources/db/migration`. The application never creates or changes tables itself.
- **Why:** Plain SQL you can read in review, the same schema in tests, locally and on Railway, and a history of every change.

## D17. Integration tests use Testcontainers with a real Postgres
- **Decision:** Tests start a throwaway Postgres 17 in Docker instead of using H2.
- **Why:** The matching depends on Postgres-only features (`pg_trgm`). H2 would pass tests that fail in production.
- **Trade-off:** Tests need Docker and take a few seconds longer to start.

## D18. Data access: Spring `JdbcClient` and plain SQL, not JPA/Hibernate
- **Decision:** Repositories use `JdbcClient` with hand-written SQL.
- **Why:** The core queries are bulk loads, a table swap and `pg_trgm` similarity searches. Those are SQL features, and JPA would hide them behind native queries anyway. Plain SQL is easier to explain and to tune with `EXPLAIN`.
- **Trade-off:** No automatic entity mapping. We write small row mappers by hand (Java records keep them short).

## D19. One database row per register line, and per "trading as" name
- **Decision:** The UK CSV lists an organisation once per route (for example Skilled Worker and Global Business Mobility), and we store each line as it is. A line "X Ltd t/a Y" is stored twice, once under each name, with the same `legal_name`.
- **Why:** Faithful to the source, so a row count can be compared with the file. A job post may show either the legal name or the trading name.
- **Trade-off:** The same company can match several rows. The API will group them by `legal_name` and list the routes (weekend 2).

## D20. Import outcomes: SUCCEEDED, REJECTED, FAILED, recorded in `import_run`
- **Decision:** REJECTED means the download worked but the data looked wrong (format changed, too few rows). FAILED means something crashed (network, bug). Both keep the old data. The import command exits with code 0 only on SUCCEEDED.
- **Why:** The two need different responses. REJECTED usually means updating the parser; FAILED is often temporary. The exit code lets Railway show the run as failed, and the healthchecks.io ping (D6) is sent only on success.

## D21. Lookup API: `GET /v1/check?country=GB&name=...`
- **Decision:** One read-only GET endpoint. It returns `outcome` (MATCH, POSSIBLE_MATCHES, NO_MATCH), `dataAsOf`, and up to 5 companies. Each company is the register lines grouped by legal name and town, with every route and rating it holds. Errors are RFC 9457 problem details (`{"status":400,"detail":"..."}`). Unknown country is 400, a country never imported is 503, and names over 200 characters are 400.
- **Why GET:** It reads and changes nothing, so browsers and a CDN can cache it later, and it is easy to try with `curl`.
- **Why group by legal name and town:** The register has one line per route (D19), but the user asks about a company. Two lines with the same name in different towns are kept apart, because they can be different organisations.
- **Why "t/a" on the query side too:** A job post might show "X t/a Y". We try each name and keep the better answer.
- **Trade-off:** Versioning in the path (`/v1`) means a breaking change is a new path and the old one must stay until old extension versions are gone.
- **Measured:** With 140,000 synthetic rows, the `%` query uses the GIN index and runs in about 0.6 ms. Writing it as `similarity(...) > 0.3` instead does a full scan in about 220 ms, because only the operator can use the index.

## D22. When to say MATCH: score at least 0.6 and a clear winner
- **Decision:** MATCH needs the best company to score at least 0.6 and beat the runner-up by more than 0.05. Anything weaker, or a near tie, is POSSIBLE_MATCHES with the candidates listed. Exact normalised matches score 1.0, so two different companies with the same name are also a near tie.
- **Why:** A wrong MATCH makes someone apply to a company that doesn't sponsor. Showing a short list for the user to pick costs one glance. Examples from the tests: "Deliveroo Hopp" scores 0.81 against "deliveroo hop" (MATCH). "Monzo" scores 0.55 against "monzo bank" (POSSIBLE_MATCHES). "Barclays" scores 0.75 against "barclays bank" and 0.6 against "barclays bank uk", so it is a MATCH for Barclays Bank PLC.
- **Changed (6 Dec 2026):** see D32. A brand name that is the start of exactly one register name plus generic words ("Monzo" and "Monzo Bank Ltd") is now a MATCH.
- **Trade-off:** Short brand names on job posts ("Monzo", "Tesco") often land in POSSIBLE_MATCHES, because pg_trgm's score falls as the register name gets longer. The thresholds were chosen from a handful of examples. They should be re-checked against real job-post names once the extension logs misses.

## D23. Extension build: TypeScript bundled with esbuild, no UI framework
- **Decision:** Plain TypeScript, bundled by a short `build.mjs` using esbuild into three scripts (content script, service worker, popup). The popup is hand-written DOM code. Tests use Vitest with jsdom.
- **Why a bundler at all:** Content scripts can't use ES module `import`, and the Chrome Web Store forbids loading code from a server, so each entry must ship as one self-contained file.
- **Why esbuild and not Vite with a Chrome-extension plugin:** Three entry points need no dev server or plugin magic. The whole build is one readable file, and it runs in milliseconds.
- **Why no Angular or React:** The popup is one form and one result box. A framework would add tens of kilobytes and a second build pipeline to explain.
- **Trade-off:** Hand-written DOM code gets tedious as the UI grows. If the settings and licence screens (weekend 5) make the popup much bigger, revisit with a small library such as Preact.

## D24. Only the service worker calls the API
- **Decision:** The content script and popup send a message (`{type:"check", name, country}`) to the service worker, which calls `GET /v1/check` and returns the answer.
- **Why:** Since Chrome 85 a content script's `fetch` counts as coming from the page's origin (linkedin.com), so it is blocked by CORS unless our API allows that origin. The service worker's requests to a host in `host_permissions` skip CORS, so the API needs no CORS settings. It is also one place for the cache, shared by every tab and the popup.
- **Trade-off:** Message-passing code between three contexts. MV3 service workers are stopped after about 30 seconds idle, so nothing may be kept in memory there (see D25).

## D25. Cache answers for 24 hours in `chrome.storage.local`
- **Decision:** Answers are stored under `check:<country>:<lower-cased name>` with a timestamp and reused for 24 hours. Errors are never cached. Expired entries are deleted when the browser starts.
- **Why:** The register changes at most daily, LinkedIn re-renders the same job many times, and from weekend 5 cached answers won't count against the free quota (D12). `storage.local` survives the service worker being stopped, and a browser restart, where an in-memory map wouldn't.
- **Trade-off:** An answer can be up to 24 hours older than the API's data. The badge always shows the register date (`dataAsOf`), so the user can see it.

## D26. The badge: a fixed corner box in a shadow root, text only
- **Decision:** One small box fixed to the bottom-right corner of the page, inside a shadow root, plus a ✓ / ? / ✗ / ! mark on the toolbar icon for that tab. Every value from the API or the page is set with `textContent`, never `innerHTML`. Every result shows the register date and the disclaimer.
- **Why a corner box and not next to the company name (the plan's first idea):** It works the same on every site, including pages where the name came from JSON-LD and there is no element to attach to, and it survives LinkedIn re-rendering the job card. Shadow DOM keeps the job site's CSS out of the badge and ours out of the site.
- **Why `textContent`:** A company name is text from someone else. Put through `innerHTML`, a name like `<img onerror=...>` would run script inside LinkedIn. A test pins this.
- **Trade-off:** The box is less visibly tied to the name, so it repeats "Job post shows X" to make the link clear.

## D27. The API address is fixed at build time
- **Decision:** `SPONSORCHECK_API_BASE` (default `http://localhost:8080`) is baked into the service worker by esbuild, and `build.mjs` writes the same host into the manifest's `host_permissions`.
- **Why:** One setting controls both places that must agree. A user-editable API address would need the extension to ask for permission to arbitrary hosts at run time, which is more code and a harder store review for no user benefit.
- **Trade-off:** Pointing the extension at another server means rebuilding it. That only matters to developers.

## D28. The backend always runs in UTC
- **Decision:** `main()` sets the JVM's default time zone to UTC before Spring starts. Tests already did this in `build.gradle.kts`.
- **Why:** The Postgres JDBC driver sends the JVM's time zone when it connects. Some Windows machines in India report the old name "Asia/Calcutta", which the Postgres 17 image rejects (`invalid value for parameter "TimeZone"`), so the app couldn't start there. One fixed zone also makes `import_run` timestamps and logs read the same on a laptop and on Railway (which runs in UTC). Register dates (`dataAsOf`) are plain dates, so they don't change.
- **Trade-off:** Local logs show UTC, not local time (India is UTC+5:30). Setting it in code, not as a `-Duser.timezone` flag, means it can't be forgotten in a run configuration, but it also can't be overridden from outside without a code change.

## D29. Check the register of the country the job is in, not always the UK
- **Decision:** The extension works out the job's country and checks that country's register. With no register (India, the US and most others) it says "No public sponsor register for India" and doesn't call the API. The Netherlands and Ireland say "coming soon" until weekend 4 imports them. Germany says there is no official list and links to the EU Blue Card page. If the page doesn't say where the job is, the badge asks the user to pick a country in the popup, which has a country picker on every check. (Joshua's call, 6 Dec 2026, after a Bengaluru job was checked against the UK register.)
- **Why:** A sponsor licence only matters in the country that issued it. "Target is a licensed UK sponsor" says nothing about a job in Bengaluru, and quietly defaulting to the UK gave confident answers to the wrong question. The plan's per-country settings (default UK) had the same flaw.
- **How the country is found** (`src/detect/country.ts`), most reliable first: JSON-LD `jobLocation.address.addressCountry` (or locality and region), then the site's location line (Indeed and Workday test ids, older LinkedIn classes), then the text of the job's header card (the largest parent, under 1,500 characters, of an `h1` or of one of the first two `/company/` links, so not the footer; LinkedIn's current layout has no `h1` for the job title, so the employer link is the anchor there), then the tab title. Text is matched as whole words against country names and big cities, because many pages only say "Bangalore 540065" or "London". At the same position the longer name wins, so "Northern Ireland" is the UK.
- **Why the extension decides "no register", not the API:** It saves a network call per job in most of the world, and the answer doesn't depend on our data. The API still rejects countries it doesn't know (D21), so the two can't disagree in a harmful way.
- **Trade-off:** The city list is hand-made and short. A job in a smaller city with no country name gets "pick a country", which costs the user one click but never gives a wrong answer. Remote jobs that name several countries take the first one mentioned. A job seeker's own nationality is not considered: an Indian citizen needs no visa for a job in India, but the extension doesn't ask who you are.

## D30. A newly injected content script takes over from an older copy
- **Decision:** When the content script starts, it sends a `sponsor-check:stop` DOM event, and any earlier copy in the tab disconnects its observer and message listener. Then the new copy starts. This replaces a `window.__sponsorCheckLoaded` flag that made a second copy exit at once.
- **Why:** After the extension is reloaded or updated, the copy already in a tab is orphaned: it keeps running but can no longer talk to the extension. It shares the page's window with any new copy, so the old flag was still set. When the popup injected a fresh copy, that copy saw the flag and exited, and the popup got no answer. On 6 Dec 2026 the popup showed "No company found" on a page that should have worked.
- **Trade-off:** A web page could send the same event and stop our script on itself. That only removes our own badge on that page, so it isn't worth defending against. The user still has to refresh tabs that were open before an update to get the automatic badge, but the popup now works without a refresh.


## D31. The visual design: the verdict as one big word on a colour block
- **Decision:** The popup and the badge show the answer as a solid colour block with one big word: "Sponsor" (green), "Maybe" (amber), "Not found" (red) or "No register" (slate), with the full sentence and the register entries under it. The word comes from a `label` field in `wording.ts`, so the wording for each country stays in one place. The popup puts the answer first, then the company and country fields, then the disclaimer, and is set in Public Sans, bundled in `dist/fonts` with its OFL licence. The badge uses the page's system font. Designed with Anthropic's `frontend-design` Claude skill (the most-installed design skill on claudemarketplaces.com, Dec 2026).
- **Why:** The whole job is a yes or no that people want at a glance on a busy job page. Joshua compared four mockups on 6 Dec 2026 (a passport-stamp look, a quiet white utility, this bold block, and a dark theme) and picked this one. The block colours were chosen for contrast: white text on the green, red and slate blocks, near-black text on amber, because white on amber is unreadable. The earlier popup also overflowed: the Check button was cut off at 340px.
- **Trade-off:** It is loud, especially the red "Not found" on someone else's site. That's intended for a tool you install to get exactly this answer, and the badge can be closed. People who can't tell red from green still get the answer, because the word says it. The badge doesn't get the bundled font, because a font file used inside a job site must be listed as a web-accessible resource, and any site can then probe for it to detect that the extension is installed.

## D32. A brand name matches its one "brand + generic words" company
- **Decision:** When the trigram rules (D22) don't give a MATCH, the API looks for register companies whose normalised name is the job post's name followed only by generic words: bank, group, holdings, uk, gb, britain, europe, emea, international, global, services, technology, technologies, tech, digital, london, financial. Legal forms such as "Ltd" are already removed by the normaliser. If exactly one company has that shape, the answer is MATCH with `matchType: "BRAND"`, and the popup labels it "Same brand". If two have it ("Barclays Bank" and "Barclays Bank UK"), the rule stays out and D22 decides. The name must be at least 3 characters.
- **Why:** On a Monzo job (Greenhouse URL `/monzo/`), the verdict was "Maybe": "monzo" scores only 0.55 against "monzo bank", because pg_trgm's score falls as the register name gets longer. But companies name their legal entities "<brand> Bank", "<brand> Group", "<brand> UK Ltd", so a prefix plus only such words is much stronger evidence than the score suggests. Requiring exactly one such company keeps the D22 rule's intent: never pick between two plausible employers.
- **Changed (6 Dec 2026):** "Exactly one company" means one normalised legal name, not one entry. The register can list the same legal name in two towns (D21 keeps those as separate entries), and that made "monzo" fall back to "Maybe" on the real register. UK company names are unique at Companies House, so one legal name is one employer, and the MATCH lists every town.
- **Rejected:** Lowering MATCH_THRESHOLD to 0.55. It would also turn genuinely uncertain pairs into MATCH. A rule that says why it matched is easier to defend than a moved number.
- **Trade-off:** The word list is hand-picked. Words such as "Solutions", "Care" or "Foods" often name a different business ("Acme Foods" isn't "Acme"), so they are left out, and those brands stay "Maybe". A brand whose only register entity is a different company that happens to share the prefix and a generic word (a small "Apex Digital Ltd" when the post means a big "Apex") would be a wrong MATCH. The popup shows the legal name, so the user can still see it.

## D33. Show what the job post says about sponsorship, next to the register answer
- **Decision:** The content script reads the job post's text, from the JSON-LD `description` if there is one, otherwise from the page's paragraphs and list items, one block at a time. It classifies sentences that mention sponsorship: "offers" ("We can sponsor visas", "visa sponsorship available", "visa support"), "no sponsorship" ("unable to offer visa sponsorship", "sponsorship is not available"), or "right to work required" ("must have the right to work in the UK"). The badge and popup quote the strongest sentence under the verdict. "No sponsorship" beats "offers", and both beat right-to-work.
- **Why:** The register says whether an employer CAN sponsor (holds a licence). The post says whether it WILL for this job. A licensed sponsor can still say "no sponsorship for this role", and a post can promise sponsorship from an employer we failed to find on the register. Quoting the sentence lets the user judge it in a second.
- **Why it doesn't change the verdict:** The register is an official source and the verdict says what it says. Mixing in parsed marketing text would make "Sponsor" mean two different things. The post is shown as the employer's own words, in quotes.
- **How negation works:** A negation counts only near the keyword, up to 40 characters before it within the same clause, or 25 after ("sponsorship is not available"). So "This role is not remote, but we sponsor visas" reads as an offer. Sponsorship without a visa or work context ("we sponsor local hackathons") is ignored.
- **Trade-off:** English only, and pattern-based. Unusual wording is missed (then nothing is shown, not something wrong), and an odd sentence can be misread. The quote is always shown, so a misread is visible.

## D34. Railway setup: one Dockerfile, dashboard settings written down in DEPLOY.md
- **Decision:** The backend builds from `backend/Dockerfile` (multi-stage: JDK + Gradle to build, JRE only to run, non-root user). The api and import services use the same image. The import service differs only by variables: `SPONSORCHECK_IMPORT_SOURCE=GB`, `SPRING_MAIN_WEB_APPLICATION_TYPE=none` and `HEALTHCHECK_URL`. Service settings (root directory, cron schedule, healthcheck path, restart policy) are set in the Railway dashboard and documented step by step in `DEPLOY.md`.
- **Why a Dockerfile:** It works the same on my machine, on Railway and on any other host, so moving off Railway later (D5's fallback) is a settings change, not a rewrite. Railway's auto-detected builder would also work, but then the Java version and start command depend on its detection rules, which I can't run locally.
- **Why variables, not a second start command:** Spring maps environment variables onto properties (relaxed binding), so one image and one entrypoint serve both roles. There is one place where the run command is defined.
- **Why not `railway.json`:** Railway deprecated config-as-code files in 2026. Services that already use them keep working until 1 January 2027, and new services can't turn them on. Its replacement (`.railway/railway.ts`, applied with the Railway CLI) is new and would add a TypeScript toolchain to a Java service for about ten settings. A written runbook is enough for two services I set up once. Revisit if the setup grows (a staging environment, more countries as separate cron services).
- **Memory:** `JAVA_TOOL_OPTIONS=-Xmx320m -XX:+UseSerialGC`. Railway bills for memory actually used, and the JVM sizes its default heap from the container limit, which on Railway is the plan's ceiling, not what I want to pay for. SerialGC is the cheapest collector for one small service. `ExitOnOutOfMemoryError` makes a heap problem a visible crash and restart instead of a slow, broken service.
- **Healthcheck ping (D6, now built):** after an import, `HealthcheckPinger` posts a one-line summary to healthchecks.io: the plain URL on SUCCEEDED, `<url>/fail` on REJECTED or FAILED. `/fail` alerts at once instead of waiting for the 2-hour grace time; a job that never runs still alerts through the missed ping. A ping that fails is retried 3 times, then logged and ignored, so an alerting outage never turns a good import into a failed run. It uses the JDK's `HttpClient`, not Spring's `RestClient`, so it is tested against a tiny JDK HTTP server without starting Spring.
- **Trade-off:** Dashboard settings aren't versioned, so a change made there isn't reviewed and can drift from `DEPLOY.md`. The image build can't be tested in CI yet (no Docker build step), so a broken Dockerfile shows up as a failed Railway deploy, while the old deploy keeps serving.

## D35. Netherlands: read the IND "Public register Work" page with Jsoup
- **Decision:** `IndSponsorRegisterSource` downloads https://ind.nl/en/public-register-recognised-sponsors/public-register-work and `IndRegisterParser` reads it with Jsoup. It takes the one table whose headings are exactly "Organisation" and "KVK (Chamber of Commerce) number", the name from each row's `<th>` and the 8-digit KvK number from its `<td>`, stored in `source_ref`. The date comes from the sentence "The overview was last updated on 1 December 2026". The API now accepts `country=NL`, and the extension calls it for Dutch jobs instead of saying "coming soon".
- **Why Jsoup and not a regex or a headless browser:** The register is only published as this page (no CSV, no API), and the table is in the HTML the server sends, so no JavaScript needs to run. Jsoup is a real HTML parser: it decodes `&amp;` and copes with markup changes that would break a regex, and it adds one small library instead of a browser.
- **Why so strict:** Same rule as the UK header check (D4). If the headings change, there isn't exactly one such table, the date sentence is missing, or a KvK cell holds something other than 8 digits, the import is REJECTED and the old data stays live. An empty KvK cell is allowed: the December 2026 page had 4 of about 13,100 rows with none (government bodies and foreign trade offices such as "JETRO Amsterdam"). I found those by running the parser on the real page before writing the rule.
- **Minimum rows 5,000:** well under the real 13,100, so a half-served page is rejected, plus the usual 20% drop check against the last good import.
- **One cron service for all registers:** `SPONSORCHECK_IMPORT_SOURCE=GB,NL`. Each register is imported in its own transaction, so a broken Dutch page doesn't stop the UK data from updating. The run exits 1 and pings `/fail` if any register failed, and the ping's text names it. A second cron service would cost more and need a second healthcheck. The IND updates monthly and we read it daily; that costs one ~1 MB page a day and means a new month shows up within a day.
- **Matching:** The normaliser already drops "B.V." and "N.V.", and now also "U.A." (cooperatives). D32's generic words gain "nederland", "netherlands" and "benelux", so "Adyen" matches "Adyen Nederland B.V." when that is the only one. The Dutch register has no towns and no routes, so the API returns `town: null` and an empty route list for Dutch matches.
- **Meaning:** "Recognised sponsor" means the IND lets this employer apply for work and highly skilled migrant permits through the faster sponsor procedure. Highly skilled migrant permits need it, so for most tech jobs a Dutch employer that isn't on the list can't sponsor that permit. The IND's other registers (research, study, exchange, au pair) aren't read.
- **Trade-off:** Scraping a page is more fragile than a file: a redesign of ind.nl breaks the import (then it is rejected and alerts, and the old data stays). The site may also block unusual clients; the request is a plain GET once a day.

## D36. Where there is no register, the job post's own words decide the colour
- **Decision (Joshua, 7 Dec 2026):** For a job in a country with no register we read (India, Germany, the US for now, and "coming soon" countries), a post that clearly offers sponsorship (D33's "offers") shows a green **Sponsor** verdict, headlined "The job post offers visa sponsorship". A post that clearly refuses it shows a red **No sponsorship**. A post that only asks for a right to work, or says nothing, stays grey "No register". The toolbar mark follows the same rule (✓, ✗, –).
- **Why:** With no register, the post is the only evidence there is, and an explicit "we sponsor visas" is exactly what the user wants to know. Grey "No register" over a post that says "visa sponsorship available" looked like the extension had missed it.
- **What this changes in D33:** D33 said the post never changes the verdict. That still holds wherever there is a register: the register is official and decides. The post decides only where there is nothing official to check.
- **Keeping it honest:** The headline says the answer comes from the post, the detail says the country has no public register, and the sentence is quoted underneath, so a green from a post never looks like a green from a government list.
- **Trade-off:** A post can promise sponsorship it doesn't deliver, and the pattern matcher can misread an unusual sentence. Both are visible to the user, because the quote is always shown.

## D37. Ireland: employment permits issued in the last 12 months, from DETE's spreadsheets
- **Decision:** `IrishPermitSource` reads DETE's "employment permits issued to companies" spreadsheets with Apache POI. It counts each employer's permits over the last 12 published months: this year's file from January to its latest month, plus the remaining months from last year's file. Employers with at least one permit in that window are stored with `permits_issued`. The API returns `permitsIssued`, and the extension says "Got 303 employment permits in Ireland in the last 12 months". `dataAsOf` is the last day of the latest month.
- **What it means:** Ireland has no sponsor licence. Any employer can apply for an employment permit for a job. So a match means "this employer recently hired people on permits", which is strong evidence it will do it again, and "Not found" means only that it hasn't recently (or used another legal name). The NO_MATCH text says exactly that.
- **Why a rolling 12 months:** The files run January to date. Reading only this year's file would drop from about 9,000 employers in December to about 2,500 in January. The 20% drop check (D4) would then reject every January import, and a January answer would say "not found" for employers who had permits a month earlier. Twelve months always covers a full year, so the size stays steady.
- **Why the parser looks for the heading row:** The layout changed between years. 2025 has a blank first heading, full month names and a "Grand Total" row at the top; 2026 has "Employer Name", "Permits Issued Jan" and a "Total" row at the bottom. The parser finds the first row (within the top 10) with month headings, then checks strictly: months must run from January with no gaps, counts must be whole numbers, and there must be one sheet. Anything else is REJECTED. A file that isn't Excel at all (for example an HTML error page) is also REJECTED, not FAILED, because the download worked.
- **Why find the link instead of building the URL:** The file names differ by year (`permits-issued-to-companies-2025.xlsx`, `employment-permits-issued-to-companies-2026.xlsx`). Each year's statistics page must link exactly one `...issued-to-companies...xlsx`. If this year's page doesn't exist yet (early January), the window is last year's file alone.
- **Checked on the real files:** January to November 2026 plus December 2025 gives 9,635 employers and 39,234 permits, which equals the files' own totals (36,794 + 2,440).
- **Trade-off:** Two downloads and a little date logic instead of one file. POI adds several MB to the jar. The data is monthly and lags by a few weeks.

## D38. Denmark: SIRI's list of Fast-track certified companies
- **Decision (country order chosen by Joshua, 7 Dec 2026: Denmark, then US, then Canada):** `SiriCertifiedSource` reads https://nyidanmark.dk/en-GB/Words-and-concepts/SIRI/Certified-companies with Jsoup, like the Dutch page (D35). One table pasted from Excel, so the headings are the first row's cells, pinned as "Name of company" and "CVR no.". The date comes from the byline "Last updated 21-10-2026". 991 companies in October 2026.
- **What it means:** Certified companies may hire through the Fast-track Scheme (faster processing, the employee can start sooner). Certification is optional: any Danish employer can hire through the Pay Limit or Positive List schemes. So "Not found" on this list explains that, instead of the usual "may use a different legal name".
- **CVR numbers:** stored in `source_ref`. The real list has two typos (a 9-digit and a 7-digit number). We never match on CVR, so any run of 6 to 10 digits is accepted; text in that column still rejects the import.
- **Matching:** The normaliser now drops Danish legal forms: A/S, ApS, P/S, I/S, K/S, IVS, AMBA, FMBA, SMBA ("A/S" becomes "a s" once the slash is a space, so it is listed as a two-word form). Brand words gain "denmark", "danmark", "nordic", "nordics", "scandinavia" ("Oticon" matches "Oticon Denmark A/S").
- **Trade-off:** A small list (about 1,000) next to the UK's 150,000, so most Danish employers will be "Not found" even when they could sponsor. The wording says so.

## D39. United States: certified H-1B filings (LCAs) from the Department of Labor, last four quarters
- **Decision (Joshua chose this source, 14 Dec 2026):** `LcaSource` reads DOL's quarterly "LCA_Disclosure_Data_FYyyyy_Qn.xlsx" files, finding them on https://www.dol.gov/agencies/eta/foreign-labor/performance. It takes the newest four consecutive quarters (12 months) and counts, per employer, cases with status "Certified" and visa class "H-1B". The count goes in `recent_count`, and the extension says "Filed 412 H-1B applications in the last 12 months". `dataAsOf` is the last day of the newest quarter.
- **What it means:** A labour condition application (LCA) is the first step of an H-1B: the employer must have one certified before it can petition USCIS. So it shows the employer is actively sponsoring, but not that USCIS approved the visa. Any US employer can sponsor, so "Not found" says they haven't filed recently, not that they can't.
- **Rejected: USCIS's H-1B Employer Data Hub.** It counts approvals, which is closer to the question, but its downloadable files stopped at FY2023. Current data is only in an interactive Tableau dashboard, with no stable file URL to automate.
- **Only "Certified" H-1B rows:** Denied and withdrawn applications don't show sponsorship. "Certified - Withdrawn" is left out too, because the employer dropped it. E-3 and H-1B1 are only for Australians, Chileans and Singaporeans, so they don't answer "will they sponsor me" for most users.
- **Big files, streamed:** Each file is over 50 MB zipped, with 100,000+ rows and about 100 columns. Loading one with POI's normal API (one object per cell) would need gigabytes. `excel-streaming-reader` reads a few hundred rows at a time and keeps the shared-strings table in a temporary file. Each file is streamed from the network to a temporary file, parsed, then deleted.
- **Counted once:** Case numbers are de-duplicated across the four files, so a case listed in two quarters counts once. That needs about 500,000 case numbers in memory, so the import service gets `-Xmx512m` (DEPLOY.md). The API service keeps 320 MB.
- **Weekly, not daily:** A source can now declare a minimum interval (`RegisterSource.minimumInterval()`). The daily run skips the US until 7 days after its last successful import, and SKIPPED counts as fine for the exit code and the healthcheck ping. New DOL files come out once a quarter, so a week is soon enough, and it avoids downloading 200+ MB every day.
- **Pinned columns, not a pinned header:** The file has about 100 columns that DOL adds to and reorders. Only the five we read are required by name (CASE_NUMBER, CASE_STATUS, VISA_CLASS, EMPLOYER_NAME, TRADE_NAME_DBA). A missing one rejects the import.
- **Trade names:** A filing with a "doing business as" name is stored as "Legal name t/a Trade name", so the importer's existing "t/a" split (D19) makes both names matchable.
- **`permits_issued` renamed `recent_count` (migration V2):** Ireland and the US both store a 12-month count, with a different meaning per country. One generic column, documented per country, instead of a second Irish-named column. The API field is `recentCount`, and the extension's cache key moved to v4 so old cached answers aren't read with the old field name.
- **Not tested on a real file:** The container's network can't reach dol.gov, and the files are too big for the tools I have. The tests use generated files with the real column names from DOL's record layout. If the real file differs, the first import is REJECTED and alerts, and nothing wrong is loaded.
- **Trade-off:** The biggest and slowest import by far, and the least direct evidence (filed, not approved). Brand words gain "usa", "us", "america", "americas", "north".


## D40. Canada: employers with a positive LMIA in the last four quarters, from ESDC's open data
- **Decision (third in Joshua's order of 7 Dec 2026: Denmark, then US, then Canada):** `LmiaSource` reads ESDC's quarterly "Employers who were issued a positive Labour Market Impact Assessment" spreadsheets (`tfwp_2026q2_pos_en.xlsx`). It takes the newest four consecutive calendar quarters and adds up the "Approved Positions" per employer, across program streams and occupations. The count goes in `recent_count` (D39), and the extension says "Approved for 8 foreign worker positions (LMIA) in the last 12 months". `dataAsOf` is the last day of the newest quarter.
- **What it means:** Canada has no sponsor licence. Most employers who hire a temporary foreign worker need a positive LMIA first, which says no Canadian was available for the job. So a match is strong evidence the employer hires from abroad. "Not found" doesn't mean they can't: some work permits skip the LMIA (intra-company transfers, CUSMA professionals), and ESDC leaves out employers whose names include a person's name. The NO_MATCH text says so.
- **Why the CKAN API, not the web page:** The Open Government Portal is built on CKAN, which has a JSON API (`package_show`) listing every file in the dataset with its URL. Reading JSON is more stable than scraping the HTML page, and the file names carry the year and quarter, so we pick the four newest English files (`_en`, not the French `_fr` twins) whatever order they are listed in. Four quarters that aren't consecutive reject the import.
- **Why approved positions, not approved LMIAs:** One LMIA can cover several positions, and positions is the number a job seeker cares about (how many people they hired from abroad). Both columns are in the file.
- **Why POI's normal API, not streaming:** Each quarter is about 500 KB with 7,000-11,000 rows, so the whole workbook fits in memory easily. Streaming (D39) is only worth its extra code for the US's 50 MB files.
- **Parser:** The sheet is named "positive" in some quarters and "Sheet1" in others, so we take the only sheet. Row 1 is a title, row 2 the headings, and numbered notes follow the data with text only in the first column. The parser finds the heading row by an "Employer" cell (within the top 10 rows), picks "Employer" and "Approved Positions" by name, and skips rows with an empty employer (the notes). A position count that isn't a whole number of at least 1 rejects the import. One employer in the real file is a bare number (10503070, a numbered Ontario company), stored as a number in Excel, so names are read with POI's `DataFormatter`, which gives the text Excel shows.
- **Redirects:** Each download URL on open.canada.ca answers with a redirect to Azure blob storage. Spring Boot's auto-configured `RestClient.Builder` follows redirects by default (`spring.http.clients.redirects` defaults to following them), so nothing extra is needed. The unit tests serve files directly, so a real run is the first proof.
- **Checked on the real files:** April to June 2026 has 6,510 employers and 21,515 positions; July to September 2025 has 10,071 and 29,818. The parser's totals match a separate count of the same files. Four quarters should give roughly 20,000 employers, so the minimum is 8,000.
- **Matching:** The normaliser drops "ULC" (unlimited liability company) and the French "Ltée", "Limitée", "Incorporée" (accents are removed first, so they become "ltee" and so on). Brand words gain "canada" and "canadian", so "Amazon Development Centre" style queries can still reach "... Canada ULC".
- **Not tested from the import service:** The container's network can't reach open.canada.ca, so the source was tested with the real files downloaded another way and with the CKAN JSON shape copied from the real answer. If the real run differs, the import is REJECTED or FAILED and alerts, and nothing wrong is loaded.
- **Trade-off:** Quarterly data that lags by about four months, and names are typed by hand at ESDC ("subject to data entry error", says the file's own note), so the same employer can appear under two spellings. Those count separately; trigram matching (D7) usually lists both.

## D41. Denmark's site is unreachable from Joshua's Indian network: fail fast with a clear message, and keep going
- **What happened (16 Dec 2026):** The local import of `GB,NL,IE,DK,US,CA` on Joshua's Windows laptop failed for DK after about 40 seconds with `ResourceAccessException: I/O error on GET request for "https://nyidanmark.dk/...": null`.
- **Cause, found by testing from the same laptop:** Not the code, not a user agent, not bot blocking, not a redirect or TLS. The laptop can't open a TCP connection to nyidanmark.dk at all (port 443 or 80): DNS resolves (188.64.159.75), the traceroute leaves India over Tata, and the SYN gets no answer. Every curl attempt, with or without a browser user agent, timed out at the connect step after 21 seconds. Other sites, including another Danish government site (virk.dk), loaded fine. So nyidanmark.dk drops connections from that ISP or region, most likely geo or IP filtering on their side. About 40 seconds = two of Windows' 21-second connect attempts.
- **Why "null":** The JDK's `ConnectException` often has no message, and Spring builds its text as "I/O error on ...: " + the cause's message.
- **Decision:** No DK-specific workaround (a proxy or VPN in code would be one more thing to run and pay for). Instead:
  1. `spring.http.clients.connect-timeout: 10s` for every register download, so an unreachable site fails in 10 seconds with "HTTP connect timed out". No read timeout, because the US files are over 50 MB.
  2. The FAILED message (log and `import_run.message`) now ends with the root cause, e.g. `(cause: java.net.ConnectException)`, so the next failure says what went wrong.
  3. Run DK from Railway, not from India. Railway's servers are not on that ISP (whether the Singapore region can reach it is untested; the US and EU regions should). Locally, `SPONSORCHECK_IMPORT_SOURCE=GB,NL,IE,US,CA` skips it, or use a VPN.
- **Does one failed source stop the rest?** It already didn't for download and parse errors: `RegisterImporter.run` turns those into a FAILED result and the loop moves on (in Joshua's run, US and CA were still to come after DK). But a database error while saving, or anything thrown outside the fetch, escaped the loop and skipped every source after it, and left that run marked RUNNING. Now the save step records FAILED, and `ImportCommand` catches anything else per source as a last safety net. The exit code is still 1 if any source failed, so healthchecks.io still alerts.
- **Interview angle:** "Timeouts are a design decision, not a default. The JDK HttpClient has no connect timeout, so a black-holed host costs whatever the OS decides. Set connect and read timeouts separately: connect should be short, read depends on payload size."

## D42. Downloads send an honest User-Agent, not Java's default and not a browser's
- **What happened (16 Dec 2026):** After D41, the US import failed straight away with `403 Forbidden` and an Akamai "Access Denied" page (errors.edgesuite.net) for https://www.dol.gov/agencies/eta/foreign-labor/performance. Ireland, the UK, the Netherlands and Canada worked from the same laptop.
- **Likely cause (not yet confirmed):** Akamai's bot rules often refuse requests whose User-Agent is a bare HTTP library, such as the JDK's `Java-http-client/21`. Akamai can also judge by IP reputation or by the TLS fingerprint, which a header change doesn't fix. A side-by-side test of different User-Agents was not run, because probing a CDN's bot rules with fake browser headers looks like evasion.
- **Decision (Joshua chose this over manual downloads or a browser User-Agent, 16 Dec 2026):** One `RestClientCustomizer` bean sets `User-Agent: sponsorcheck/0.1 (+https://github.com/joshde3/sponsorcheck)` on every register download (`sponsorcheck.http.user-agent`). Boot applies every customizer bean to the shared `RestClient.Builder`, so all six sources get it without touching their code.
- **Why not pretend to be Chrome:** It might get through, but it deliberately gets round the site's own rules, it breaks without warning whenever Akamai changes its checks, and it is hard to defend in an interview or to the site's owners. Naming the app is what well-behaved crawlers do, and site owners can then contact us or allow us.
- **If DOL still says 403:** The fallback is to read the four quarterly LCA files from a folder after downloading them by hand in a browser (four files a quarter). Joshua decides.
- **Also:** Failure messages are capped at 500 characters, because an HTTP error's text includes the whole response body (Akamai's HTML page filled several log lines).
