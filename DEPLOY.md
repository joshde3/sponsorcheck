# Deploying to Railway

One Railway project with three services: **Postgres**, **api** and **import**. Both app
services build the same `backend/Dockerfile` and differ only in their variables
(DECISIONS.md D34). Settings are made in the Railway dashboard and written down here,
because Railway's `railway.json` config files can't be used by new services any more (D34).

Cost guard first: in **Workspace → Usage**, set a usage limit (for example $10) so a
mistake can't run up a bill (D5).

## 1. Postgres

1. **New → Database → PostgreSQL.** Keep the name `Postgres`, because the variables below refer to it.
2. Nothing else to do. Flyway creates the tables and the `pg_trgm` extension when the api
   service first starts.

## 2. api service

1. **New → GitHub Repo → joshde3/sponsorcheck.** Rename the service to `api`.
2. **Settings → Source:** Root Directory `/backend`. Watch Paths `/backend/**`, so a change to
   the extension doesn't redeploy the backend.
3. **Settings → Build:** Railway finds `backend/Dockerfile` by itself. Leave the start command empty.
4. **Settings → Deploy:** Healthcheck Path `/actuator/health`. Restart policy: On Failure.
   Serverless (sleeping) stays off (D5).
5. **Variables** (the `${{...}}` parts are Railway references, typed as shown):
   ```
   DATABASE_URL=jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}
   DATABASE_USER=${{Postgres.PGUSER}}
   DATABASE_PASSWORD=${{Postgres.PGPASSWORD}}
   ```
   `PGHOST` is the private `*.railway.internal` address, so database traffic never leaves
   Railway and costs no egress. Spring needs the `jdbc:` form, which is why we don't reuse
   Railway's own `DATABASE_URL` (it starts with `postgresql://`).
6. **Settings → Networking → Generate Domain.** This gives `https://<something>.up.railway.app`.
   Railway sets `PORT` and the app listens on it.
7. Check: `curl https://<domain>/actuator/health` prints `{"status":"UP"}`.

## 3. healthchecks.io

1. Sign up (free plan) and **Add Check**, named `sponsorcheck import`.
2. Schedule: **Cron**, `0 6 * * *`, time zone UTC, grace time 2 hours.
3. Copy its ping URL (`https://hc-ping.com/<uuid>`). The UUID is a secret of sorts: anyone with
   it can mark the check as fine. Keep it in Railway variables only, never in git.
4. Under **Integrations**, keep email on.

## 4. import service

1. **New → GitHub Repo → joshde3/sponsorcheck** again. Rename it to `import`.
2. Same Root Directory `/backend` and Watch Paths `/backend/**`.
3. **Settings → Deploy:** Cron Schedule `0 6 * * *` (UTC). Restart policy: **Never**. A failed
   import should alert, not loop. No healthcheck path and no domain.
4. **Variables:** the same three database lines as the api service, plus
   ```
   SPONSORCHECK_IMPORT_SOURCE=GB,NL,IE,DK,US,CA
   SPRING_MAIN_WEB_APPLICATION_TYPE=none
   HEALTHCHECK_URL=https://hc-ping.com/<uuid>
   JAVA_TOOL_OPTIONS=-Xmx512m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError
   ```
   The larger heap is for the US files (D39): about 500,000 H-1B case numbers are kept in memory
   to count each case once. The US part runs once a week; the other days it is skipped and the
   job uses its usual small amount of memory for the other registers.
   Spring maps `SPONSORCHECK_IMPORT_SOURCE` to `sponsorcheck.import.source`, which switches on
   the import command (D3). With no web server, the app imports each listed register and exits:
   code 0 when every one is live, 1 when any failed. One healthchecks.io ping covers the whole
   run, and its log says which register failed (D35).
5. First run: either wait for 06:00 UTC, or set the schedule to `*/5 * * * *` for one run and then
   put it back to `0 6 * * *`. The log shows one
   line per register (about 151,000 rows for GB, 13,000 for NL, 9,600 for IE, 990 for DK, and tens of thousands of employers for US; the first US run takes a few minutes), and healthchecks.io shows a green ping.
6. Check the data: `curl "https://<domain>/v1/check?country=GB&name=monzo"` and
   `curl "https://<domain>/v1/check?country=NL&name=booking.com"` and
   `curl "https://<domain>/v1/check?country=IE&name=google"`.

## 5. The extension

Build it against the deployed API and load `extension/dist` again:

```
cd extension
npm ci
SPONSORCHECK_API_BASE=https://<domain> npm run build      # macOS/Linux
$env:SPONSORCHECK_API_BASE="https://<domain>"; npm run build   # Windows PowerShell
```

The build writes that origin into `host_permissions`, so the extension may call only that API.

## What to check after a pause

- healthchecks.io shows a recent green ping. If not, the import service log says why.
- Railway **Usage** is around $5 a month.
- The card on the Railway account hasn't expired (D5's risk while paused).
