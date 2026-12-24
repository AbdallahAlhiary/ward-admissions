# Ward Admissions

A web application for running the inpatient side of a single hospital. It
covers patient registration, a live bed board, admissions and transfers
between wards, procedure orders and the nurse worklist that carries them out,
discharge, staff administration and operational reports. The server is Java 25
and Spring Boot on PostgreSQL. The browser app is React and TypeScript.

**Live demo: [ward-admissions.pages.dev](https://ward-admissions.pages.dev)**.
Choose a role on the sign-in page; no account is needed. The server sleeps
when nobody is using it, so the first visit can take a minute or two to start.

It is a portfolio project built on fictional data. It is not a clinical system
and has not been assessed against any healthcare regulation (see
[Limitations](#limitations)).

![Hospital overview for an administrator](docs/screenshots/overview.png)

## Where it came from

The project started as **Smart Care**, a Java console application I wrote for
an Advanced Programming module at university. That submission is kept
unchanged in [`legacy/smart-care`](legacy/smart-care), with its original
tests, and the build checks that its files still match the submitted ones byte
for byte.

Running the original turned up the problems this rebuild set out to fix
([full audit](docs/legacy-audit.md)):

| Smart Care | Ward Admissions |
| --- | --- |
| No login: the user picks a role from a menu and types any doctor ID | Staff accounts with server-side sessions, and every action attributed to the signed-in user |
| The same patient could be admitted three times; end dates before start dates and 40/13/2026 were accepted | One active admission per patient and no overlapping bed stays, enforced in the service and again by PostgreSQL |
| A procedure could be marked done twice, and after discharge | Orders close once; a discharge cancels what is still open, and a late completion is refused |
| Data written to text files and never read back | PostgreSQL with Flyway migrations; data survives restarts |
| XML reports built by string concatenation, broken by an `&` in a name | Reports as JSON, CSV, text and XML from proper writers, with spreadsheet formulas neutralised in CSV |
| A letter typed at a number prompt ended the program | Validated requests with field-level errors in a consistent format |

[`docs/architecture.md`](docs/architecture.md) shows how each part of the
original design (the proxy that checked roles, the section/room/bed model, the
report types) carries into the new system.

## What it does

There are three roles, and each gets its own workspace.

- **Doctors** search and register patients, admit them to a free bed with a
  planned discharge date, change the plan, order procedures, hand a patient
  over to another doctor and discharge them.
- **Nurses** work from a worklist of procedures on their wards, ordered by
  what is overdue. They record a procedure as done (or not done, with a
  reason), transfer patients between beds and wards, and register patients.
- **Administrators** manage staff accounts and ward assignments, wards, rooms
  and beds (including taking a bed out of service), the procedure catalogue,
  operational reports and the audit trail. They never see individual patient
  records.

The screens are meant to be worked with, not only read:

- The **bed board** is a floor plan. Drag a patient onto a free bed, or use the
  Move button, and confirm the transfer.
- The same board as a **timeline** shows every stay as a bar. A doctor pulls
  the end of a bar to change the planned discharge.
- The **hospital overview** answers "when do we run out of beds?" for a number
  of new patients a day that you choose.
- **Ctrl K** finds a patient, a bed or a page from anywhere.

| Bed board, floor plan (doctor) | Bed board, timeline (doctor) |
| --- | --- |
| ![Floor plan of two wards](docs/screenshots/bed-board.png) | ![Stays on a calendar](docs/screenshots/timeline.png) |

Who may see a patient depends on where the patient is, not only on the role:

- A nurse sees patients currently on their wards. Access ends when the
  patient leaves.
- A doctor sees patients on their wards and patients they attend or have
  attended.
- A patient who has been registered but never admitted has no clinical record
  yet, so any doctor or nurse can open and correct the registration until the
  first admission.
- The bed board shows names only to staff who may open the record; everyone
  else sees an occupied bed.
- Every record view and every refused attempt is written to an append-only
  audit trail.

The rules are listed in [`docs/business-rules.md`](docs/business-rules.md)
and the access model in [ADR 0008](docs/adr/0008-access-model.md).

| Nurse worklist | Admission (doctor) |
| --- | --- |
| ![Nurse worklist](docs/screenshots/worklist.png) | ![Admission page](docs/screenshots/admission.png) |

| Hospital overview (dark theme) | Bed board (phone) |
| --- | --- |
| ![Overview in the dark theme](docs/screenshots/overview-dark.png) | ![Bed board on a phone](docs/screenshots/bed-board-phone.png) |

## Architecture

```mermaid
flowchart LR
  B["Browser<br/>React + TypeScript"] -- "HTTPS, same origin<br/>session cookie + CSRF header" --> F["Pages Function<br/>/api/* allow-list"]
  F -- "HTTPS + shared secret" --> A["Spring Boot API<br/>Java 25"]
  A -- "JDBC as restricted role ward_app" --> D[("PostgreSQL 18")]
  M["Flyway, as schema owner"] -.-> D
```

- **One service, organised by feature.** Patients, wards, admissions,
  procedures, staff, access, audit, auth and reports each have `domain`,
  `application`, `infrastructure` and `web` layers. The domain and use cases
  are plain Java; ArchUnit fails the build if they import Spring or JDBC
  ([ADR 0001](docs/adr/0001-modular-monolith-on-java.md),
  [ADR 0007](docs/adr/0007-application-core.md)).
- **Plain JDBC** rather than JPA, so every query and lock is visible
  ([ADR 0002](docs/adr/0002-jdbc-instead-of-jpa.md)).
- **A restricted database role.** The application connects as `ward_app`,
  which cannot change the schema, delete clinical records or rewrite the audit
  trail. Migrations run as the owner
  ([ADR 0009](docs/adr/0009-persistence-and-transactions.md)).
- **Same-origin API.** The browser only talks to the site's own host. A
  Cloudflare Pages Function forwards an allow-list of `/api` paths and headers
  to the API with a shared secret, so cookies are first-party and the API
  answers 404 to anyone else
  ([ADR 0010](docs/adr/0010-same-origin-api-and-sessions.md)).
- **A typed client.** The browser's API client is generated from the OpenAPI
  contract, and a check fails when they drift apart
  ([ADR 0012](docs/adr/0012-web-app.md), [`docs/frontend.md`](docs/frontend.md)).

### Data model

```mermaid
erDiagram
  ward ||--o{ room : has
  room ||--o{ bed : has
  staff_member }o--o{ ward : "assigned via staff_ward"
  patient ||--o{ admission : has
  staff_member ||--o{ admission : attends
  admission ||--|{ bed_stay : "moves through"
  bed ||--o{ bed_stay : hosts
  admission ||--o{ procedure_order : has
  procedure_type ||--o{ procedure_order : "ordered as"
  staff_member ||--o| staff_credential : "signs in with"
```

Alongside these are `audit_event` (append-only), `idempotency_record`,
`login_throttle`, Spring Session's tables and `system_setting`. The schema is
in [`backend/src/main/resources/db/migration`](backend/src/main/resources/db/migration).

### Rules the database enforces as well

The services check every rule first, so users get a clear message. The
database checks the important ones again, so a bug or a race cannot break
them:

- one active admission per patient (partial unique index);
- no two stays in the same bed at overlapping times (`EXCLUDE` constraint on
  a time range);
- a bed belongs to its room's ward, and a stay to its bed's ward (composite
  foreign keys);
- no procedure change on a discharged admission, and no discharge with
  procedures still pending (triggers, one of them deferred);
- the audit trail refuses `UPDATE`, `DELETE` and `TRUNCATE`.

### Concurrency

- Admitting and transferring lock the chosen bed, so 24 simultaneous requests
  for the last free bed produce exactly one admission
  ([ADR 0003](docs/adr/0003-bed-allocation-locking.md)).
- Every record carries a version. An edit based on stale data is refused with
  409, and the app asks the user to reload rather than overwrite someone
  else's change.
- Every write carries an idempotency key, so a double click or a retry after
  a dropped connection applies once and returns the first result.
- Lock and statement timeouts turn a stuck lock into a retryable conflict
  rather than a hung request.

Each of these has a test against a real PostgreSQL 18, including a transfer
racing a discharge, a procedure completion racing the discharge that cancels
it, and a mixed workload that must never deadlock.

## Security

- Staff sign in with a username and password (bcrypt). Sessions live in
  PostgreSQL behind a `Secure`, `HttpOnly`, `SameSite=Lax` `__Host-` cookie,
  and the session id changes at sign-in. Deactivating an account or resetting
  its password ends all of its sessions at once.
- CSRF protection uses a cookie-to-header token. Repeated failed sign-ins are
  slowed per account and per address. Passwords set by an administrator are
  temporary and must be changed at the next sign-in.
- Authorization is checked inside each use case, not only in controllers, and
  every endpoint is tested as every role and with edited ids and bodies.
- All SQL is parameterised. Errors follow RFC 9457 and never contain stack
  traces or SQL.
- The site sends a strict Content Security Policy (no inline scripts) and
  refuses framing. No session token or patient data is kept in browser
  storage.

Details, including known gaps, are in [`docs/security.md`](docs/security.md).

## Tests

GitHub Actions runs every suite on each push to `main`
([workflow](.github/workflows/ci.yml)). Results on 24 December 2026:

| Suite | What it covers | Result |
| --- | --- | --- |
| Backend (JUnit, Testcontainers) | Domain rules, every use case on PostgreSQL 18 as the restricted role, schema constraints, concurrency, failures and restarts, every endpoint as every role, OpenAPI contract | 416 passed |
| Legacy (JUnit) | The original coursework's 9 tests, unchanged | 9 passed |
| Frontend (Vitest) | App logic and the Pages Function | 43 passed |
| Browser journeys (Playwright) | Every role's workflows, drag and keyboard moves, failures, conflicts and accessibility against the real API and database | 36 tests per browser, 108 passed |
| Proxy journeys (Playwright) | The built app behind the Function in `wrangler pages dev` over HTTPS: cookies, CSRF, headers, caching, no open proxy | 11 tests per browser, 33 passed |

The journeys of the first release were also run against the live site in all three browsers, apart
from the ones that need direct database access or create staff accounts.

Playwright's WebKit is close to Safari's engine but is not Safari, so real
Safari on macOS and iOS has not been tested.

## Running it locally

Requirements: JDK 25 (Gradle downloads it if missing), Docker, Node 22.

```sh
./gradlew check                        # backend + legacy tests (Docker provides PostgreSQL)
docker compose up -d postgres          # local database on :5432
./gradlew :backend:bootRun             # API on :8080 with the `local` profile
cd frontend && npm ci && npm run dev   # app on :5173, forwards /api to :8080
```

To run with the demo data and demo accounts:

```sh
SPRING_PROFILES_ACTIVE=local,demo DEMO_PASSWORD='choose a demo password' ./gradlew :backend:bootRun
```

Then sign in as `demo.admin`, `demo.doctor` or `demo.nurse` with that
password. A database that has run the demo profile needs it from then on;
`docker compose down -v` starts clean.

Browser tests:

```sh
JAVA_HOME=<JDK 25> scripts/web-e2e.sh     # every role's journeys
JAVA_HOME=<JDK 25> scripts/proxy-e2e.sh   # the built app behind the Function, over HTTPS
```

Both start PostgreSQL in Docker and the API in the demo profile, and stop
everything afterwards. `E2E_BROWSERS` and `PROXY_E2E_BROWSERS` choose
browsers. `PLAYWRIGHT_IMAGE=mcr.microsoft.com/playwright:v1.65.2-noble` runs
them in Playwright's Docker image instead of a local install. Without that
image, the proxy test needs `ward-admissions.test` to resolve to `127.0.0.1`.

### Settings

There are no built-in credentials. A missing required setting stops startup.

| Variable | Needed | Meaning |
| --- | --- | --- |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | yes | The application's restricted database login |
| `SPRING_FLYWAY_USER`, `SPRING_FLYWAY_PASSWORD` | recommended | The schema owner, used only for migrations |
| `PROXY_SHARED_SECRET` | yes | At least 32 characters; the Pages Function sends the same value |
| `BOOTSTRAP_ADMIN_USERNAME`, `BOOTSTRAP_ADMIN_PASSWORD` | first start | Creates the first administrator, with a temporary password |
| `SPRING_PROFILES_ACTIVE=demo`, `DEMO_PASSWORD` | demo only | Fictional hospital with public sign-ins |
| `HOSPITAL_ZONE` | no | Hospital time zone, default `Asia/Amman` |
| `LOG_FORMAT=ecs` | no | Structured JSON logs |

## Free hosting

The live demo costs nothing and needs no payment card:

- **Cloudflare Pages** serves the app and runs the `/api` Function. Static
  files do not sleep.
- **Render** (free web service) runs the API from `backend/Dockerfile`, a JVM
  image with an ahead-of-time class cache.
- **Neon** (free plan) hosts PostgreSQL.

Render's free services sleep after 15 minutes without traffic, so the first
visit after a quiet spell waits while the API starts. On the live site that took
76 seconds one time and a little over two minutes another. The app says so
instead of showing an error, and keeps checking until the API answers. Neon also pauses after 5 minutes idle and resumes on the next query.

Setup steps, limits and the reasons for each choice are in
[`docs/deployment.md`](docs/deployment.md) and
[ADR 0005](docs/adr/0005-free-hosting-topology.md). Startup and memory were
measured under free-tier CPU and memory limits in
[`measurements/`](measurements).

## The demo

The `demo` profile seeds a fictional hospital with two weeks of history and
three public accounts, one per role
([ADR 0011](docs/adr/0011-demo-environment.md)). It resets every six hours,
and at startup if the data is older than that, because a sleeping free
service misses its scheduled resets. The demo administrator can also reset it,
at most every 5 minutes. Each client address may make 30 changes a minute.
Only invented data may be entered.

## Limitations

- Not a clinical system. There are no clinical notes, medications, results,
  billing or integrations, and no assessment against any healthcare
  regulation.
- Single hospital and single time zone.
- No multi-factor sign-in and no self-service password reset (an
  administrator resets passwords).
- The demo write limit is kept in memory, per instance.
- Tested in Playwright's Chromium, Firefox and WebKit, not in real Safari.
- The demo runs on free plans: it sleeps when idle, and stops for a while if a
  monthly or daily allowance runs out.
- Java dependencies have not been scanned against a vulnerability database;
  Dependabot proposes updates weekly. `npm audit` reported no known
  vulnerabilities before release.

## Documentation

- [Architecture](docs/architecture.md), [business rules](docs/business-rules.md),
  [API guide](docs/api.md) and [OpenAPI](docs/api/openapi.json)
- [Security](docs/security.md), [web app](docs/frontend.md),
  [deployment](docs/deployment.md), [audit of the original](docs/legacy-audit.md)
- Decisions ([`docs/adr`](docs/adr)):
  1. [Modular monolith on Java](docs/adr/0001-modular-monolith-on-java.md)
  2. [JDBC instead of JPA](docs/adr/0002-jdbc-instead-of-jpa.md)
  3. [Bed allocation locking](docs/adr/0003-bed-allocation-locking.md)
  4. [Session authentication](docs/adr/0004-session-authentication.md)
  5. [Free hosting](docs/adr/0005-free-hosting-topology.md)
  6. [Legacy baseline](docs/adr/0006-legacy-baseline.md)
  7. [Application core](docs/adr/0007-application-core.md)
  8. [Access model](docs/adr/0008-access-model.md)
  9. [Persistence and transactions](docs/adr/0009-persistence-and-transactions.md)
  10. [Same-origin API and sessions](docs/adr/0010-same-origin-api-and-sessions.md)
  11. [Demo environment](docs/adr/0011-demo-environment.md)
  12. [Web app](docs/adr/0012-web-app.md)

## Licence

The application, tests and documentation are under the [MIT licence](LICENSE).
The original coursework in [`legacy/smart-care`](legacy/smart-care) is
excluded and keeps its own [notice](legacy/smart-care/NOTICE). The web app's
build includes `third-party-licenses.txt`, listing the open-source packages
shipped to the browser with their licences. The Gradle wrapper
(`gradle/wrapper`) is distributed by Gradle under the Apache License 2.0.

## Repository layout

```
backend/            Spring Boot API, migrations, Dockerfile
frontend/           React + TypeScript app; functions/ and proxy/ hold the Pages Function
legacy/smart-care/  the original coursework, unchanged
docs/               architecture, decisions, deployment, screenshots
measurements/       startup and memory under hosting limits
scripts/            browser test, measurement and outage scripts
render.yaml         Render Blueprint for the API
```

---

Abdallah Catoua Al-Hiary
