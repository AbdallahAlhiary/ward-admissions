# Ward Admissions

Admissions and ward operations for a single hospital: patient registration, a
bed board, admit / transfer / extend / discharge, procedure orders with a nurse
worklist, staff administration and operational reports. Java 25 and Spring Boot
on the server, PostgreSQL for storage, React and TypeScript in the browser.

> **Status:** runs locally end to end: the API on PostgreSQL, the web app for
> administrators, doctors and nurses, and the same-origin proxy the site will
> use, tested together in Chromium, Firefox and WebKit. Nothing is deployed
> yet.

The project started as **Smart Care**, a Java console application I wrote for
an Advanced Programming module in 2026. That code is kept unchanged in
[`legacy/smart-care`](legacy/smart-care) as the baseline, with its original
tests. [`docs/legacy-audit.md`](docs/legacy-audit.md) lists what it got wrong,
and [`docs/architecture.md`](docs/architecture.md) shows how each part of its
design carries into the new system.

## What is in place

- Gradle build (Java 25 toolchain) with the original project as a subproject,
  and a check that its sources still match the submitted files byte for byte.
- Spring Boot API skeleton: deny-by-default security, CSRF, secure session
  settings, health probes, Flyway migrations on PostgreSQL 18.
- Architecture rules (ArchUnit) that keep the domain and use cases free of
  framework code.
- The hospital core in plain Java: patient registration with duplicate
  detection, wards, rooms and beds, admit / transfer / extend / discharge,
  procedure orders and a nurse worklist, staff and ward assignments. Every
  change is versioned, repeat-safe and audited, and record access follows the
  patient's ward and doctor ([business rules](docs/business-rules.md),
  [access model](docs/adr/0008-access-model.md)).
- The PostgreSQL schema for all of it, with constraints that back the rules
  even if the code were wrong: no overlapping bed stays, one active admission
  per patient, an append-only audit table.
- PostgreSQL adapters (plain JDBC) for every repository, wired by Spring. The
  application connects as a restricted database role that cannot change the
  schema, delete clinical records or rewrite the audit trail; migrations run as
  the owner ([ADR 0009](docs/adr/0009-persistence-and-transactions.md)).
- Every service test runs against PostgreSQL 18 as that restricted role.
  Concurrency tests on the real database: 24 simultaneous requests for the
  last free bed produce exactly one admission, a transfer and a discharge of
  the same patient never both apply, a procedure can never be recorded after
  the discharge that cancelled it, and a mixed workload never deadlocks.
- Failure and recovery tests: real database errors part-way through an
  operation leave nothing behind, locks held too long time out as a retryable
  conflict, data and repeat-safe requests survive an application restart, and
  readiness (not liveness) follows a database outage.
- A configurable hospital time zone (default `Asia/Amman`) for calendar rules,
  with all event times stored as UTC instants.
- Staff sign-in with server-side sessions in PostgreSQL, CSRF protection,
  sign-in throttling, temporary passwords, and an audit of every sign-in,
  sign-out and refusal ([security design](docs/security.md)).
- The REST API for everything above (45 operations), with RFC 9457 error
  responses, request ids, idempotency keys for retries and optimistic
  versioning ([API guide](docs/api.md), [OpenAPI](docs/api/openapi.json)).
- Every operation tested through HTTP against every kind of user, and against
  edited ids and request bodies.
- Operational reports from the stored data (occupancy, admissions and
  discharges, length of stay, procedure completion and turnaround,
  outstanding work, bed utilisation) as JSON, CSV, text or XML.
- The Cloudflare Pages Function that will put the API on the site's own
  origin, with unit tests and a browser test through `wrangler pages dev`
  ([ADR 10](docs/adr/0010-same-origin-api-and-sessions.md)).
- A demo profile with invented patients and two weeks of history, three demo
  accounts and a safe reset ([ADR 11](docs/adr/0011-demo-environment.md)).
- A regression test for each defect found in the original coursework.
- The web app ([`docs/frontend.md`](docs/frontend.md)): a workspace per role,
  a bed board that shows names only to staff who may open the record, a nurse
  worklist ordered by what is overdue, and every workflow above, on a client
  generated from the OpenAPI contract. It handles a sleeping server, lost
  connections and conflicting edits without inventing progress or success,
  and works on phones, tablets and desktops in light and dark themes.
- Two container images, a JVM image with a JDK AOT cache and a GraalVM native
  image, measured for startup, memory, load and database outages under
  free-tier limits ([`measurements/`](measurements),
  [ADR 0005](docs/adr/0005-free-hosting-topology.md)).

## Running it

Requirements: JDK 25 (Gradle downloads it if missing), Docker, Node 22.

```sh
./gradlew check                    # legacy + backend tests (uses Docker for PostgreSQL)
docker compose up -d postgres      # local database on :5432
./gradlew :backend:bootRun         # API on :8080 with the `local` profile
cd frontend && npm ci && npm run dev   # UI on :5173, proxies /api and /actuator
```

The `local` profile uses the compose database, plain-HTTP cookie names and no
proxy secret. To get the demo data locally as well:

```sh
SPRING_PROFILES_ACTIVE=local,demo DEMO_PASSWORD='choose a demo password' ./gradlew :backend:bootRun
```

then sign in as `demo.admin`, `demo.doctor` or `demo.nurse` with that
password. Everything else is fictional and is reset every six hours. A
database that has run the demo profile keeps needing it (Flyway will not start
without the demo migration it applied); `docker compose down -v` starts clean.

### Settings outside the `local` profile

There are no built-in credentials or secrets; a missing one stops startup.

| Variable | Needed | Meaning |
| --- | --- | --- |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | yes | The application's (restricted) database login |
| `SPRING_FLYWAY_USER`, `SPRING_FLYWAY_PASSWORD` | recommended | The schema owner, used only for migrations |
| `PROXY_SHARED_SECRET` | yes | At least 32 characters; the Pages Function sends the same value |
| `BOOTSTRAP_ADMIN_USERNAME`, `BOOTSTRAP_ADMIN_PASSWORD` | first start | Creates the first administrator with a temporary password |
| `SPRING_PROFILES_ACTIVE=demo`, `DEMO_PASSWORD` | demo only | Seeded demo with public sign-ins |
| `HOSPITAL_ZONE` | no | Hospital time zone, default `Asia/Amman` |
| `LOG_FORMAT=ecs` | no | Structured JSON logs |

The Pages Function needs `API_ORIGIN` (the API's https origin) and
`PROXY_SHARED_SECRET`.

### Tests

```sh
./gradlew check                          # 402 backend tests on PostgreSQL 18, 9 legacy tests
cd frontend && npm test                  # Vitest: app logic and the Pages Function
cd frontend && npm run api:check         # generated client matches docs/api/openapi.json
JAVA_HOME=<JDK 25> scripts/web-e2e.sh    # every role's journeys in real browsers
JAVA_HOME=<JDK 25> scripts/proxy-e2e.sh  # the built app behind the Function in wrangler, over HTTPS
```

Both browser scripts start PostgreSQL in Docker and the API in the demo
profile, run Playwright in Chromium, Firefox and WebKit, and stop everything
afterwards. `E2E_BROWSERS` / `PROXY_E2E_BROWSERS` pick browsers, and
`PLAYWRIGHT_IMAGE=mcr.microsoft.com/playwright:v1.65.2-noble` runs them from
Playwright's Docker image instead of a local install. Without that image,
the proxy test needs `ward-admissions.test` to resolve to `127.0.0.1` (one
line in `/etc/hosts`).

## Repository layout

```
backend/            Spring Boot API
frontend/           React + TypeScript app; functions/ and proxy/ hold the Pages Function
legacy/smart-care/  original university submission (unchanged)
docs/               architecture, decisions (adr/), audit of the original
measurements/       startup and memory results under hosting limits
scripts/            measurement and outage scripts
```

## Not a clinical system

This is a portfolio project. It runs on fictional data only. It has not been
assessed against any healthcare regulation and must not be used with real
patient information.

---

Abdallah Catoua Al-Hiary
