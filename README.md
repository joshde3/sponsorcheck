# Sponsor Check

A Chrome extension (Manifest V3) that shows whether the employer on the job post you are viewing is on a public visa sponsor register (UK, Netherlands, Ireland).

> Data comes from public government registers and may be out of date. This is not legal advice. Always confirm sponsorship with the employer.

## Layout

| Folder | What |
|---|---|
| `backend/` | Spring Boot API (`GET /v1/check`) and the register import job. Java 21, Gradle, Postgres |
| `extension/` | Chrome extension (Manifest V3, TypeScript). Build and load it: see `extension/README.md` |
| `DECISIONS.md` | Every design decision, why, and what it costs |

## Run the backend locally

```bash
docker compose up -d          # local Postgres 17
cp .env.example .env          # local-only settings, never committed
set -a; . ./.env; set +a      # load .env into this shell
cd backend && ./gradlew bootRun
curl localhost:8080/actuator/health
```

Check a company (after an import):

```bash
curl 'localhost:8080/v1/check?country=GB&name=Monzo%20Bank'
# {"country":"GB","query":"Monzo Bank","outcome":"MATCH","dataAsOf":"2026-11-19",
#  "matches":[{"legalName":"Monzo Bank Limited","town":"London","matchType":"EXACT","score":1.0,
#              "routes":[{"route":"Skilled Worker","rating":"Worker (A rating)"}, ...]}]}
```

Run one import (what the Railway cron job runs), then exit:

```bash
cd backend && ./gradlew bootJar
java -jar build/libs/sponsorcheck-backend-0.1.0.jar \
  --spring.main.web-application-type=none --sponsorcheck.import.source=GB
# exit code 0 = new data is live; see the import_run table for details
```

Tests start their own Postgres in Docker: `cd backend && ./gradlew test`.

## Deploying

See [DEPLOY.md](DEPLOY.md) for the Railway setup (Postgres, api, daily import cron, healthchecks.io alert).
