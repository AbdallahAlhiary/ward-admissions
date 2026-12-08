# Architecture

Ward Admissions is a modular monolith: one Spring Boot service, one PostgreSQL
database and one React single-page app. The scope is admissions and ward
operations for a single hospital. Patients, beds, admissions, procedure orders,
staff and the audit trail live there. Clinical records, pharmacy and billing
do not. The browser side is described in [frontend.md](frontend.md) and
[ADR 0012](adr/0012-web-app.md).

This document describes the target system. The notes marked *Stage 1* to
*Stage 3* say what exists today.

## Runtime

```
Browser (React + TypeScript, static files)
   |  HTTPS to the site's own origin: session cookie + X-XSRF-TOKEN header
   v
Pages Function on /api/* (forwards an allow-list, adds the proxy secret)
   |  HTTPS
   v
Spring Boot API (Java 25)
   |  JDBC, pool of 5, as the restricted role ward_app
   v
PostgreSQL 18 (Flyway-managed schema, migrated as the owner)
```

In the hosted demo the static files are served from Cloudflare Pages, the API
from a Render free web service and the database from Neon's free tier (see
[ADR 0005](adr/0005-free-hosting-topology.md)). The browser only talks to the
Pages host: `/api/*` is forwarded to Render by a Pages Function, so the session
cookie is first-party ([ADR 0010](adr/0010-same-origin-api-and-sessions.md)). Locally, `compose.yaml` runs
PostgreSQL and, with the `full` profile, the API image.

## Code layout

The backend is organised by feature, each split into the same four layers:

```
io.github.abdallahalhiary.wardadmissions
  patient/      registration, search, demographics, duplicate detection
  ward/         wards, rooms, beds, out-of-service, occupancy, bed board
  admission/    admit, transfer, extend, change attending, discharge
  procedure/    catalogue, orders, nurse worklist
  staff/        accounts, roles, ward assignments
  access/       who may see and act on which patient (one policy class)
  audit/        append-only audit events; the administrator's redacted view
  auth/         sign-in, passwords, throttling, sessions ending
  report/       operational reports and their CSV, text and XML exports
  shared/       typed errors, validation, transactions, idempotency
  demo/         fictional seed data and the reset (demo profile only)
  platform/     security filters, proxy gate, time, error handling, wiring
```

Inside a feature:

| Layer | Contains | May depend on |
| --- | --- | --- |
| `domain` | Entities, value objects, domain rules and exceptions. Plain Java | nothing outside the JDK |
| `application` | One service per use case, transaction boundaries, ports (repository interfaces) | `domain` |
| `infrastructure` | JDBC repositories, external adapters | `application`, `domain` |
| `web` | REST controllers, request/response records, validation | `application`, `domain` |

These rules are enforced by `ArchitectureRulesTest` (ArchUnit), so a domain
class that imports Spring, or an application service that reaches into a
controller, fails the build. The application layer is held to the same rule as
the domain: no Spring, no JDBC. Services are plain classes that Spring will wire
from the outside.

*Stage 2:* the `domain` and `application` layers of every feature exist.
*Stage 3:* each port has one JDBC adapter in `infrastructure`, wired in
`platform/wiring/CoreConfiguration`. The in-memory test doubles were removed;
the service tests run against PostgreSQL ([ADR 0009](adr/0009-persistence-and-transactions.md)).
*Stage 4:* the `web` layer (thin REST controllers), sign-in, reports, the
proxy and the demo ([api.md](api.md), [security.md](security.md)). How the use cases
work is described in [ADR 0007](adr/0007-application-core.md), and who may do
what in [ADR 0008](adr/0008-access-model.md). Every enforced rule is listed in
[business-rules.md](business-rules.md).

## How the original design carries over

| Smart Care (2025/26) | Ward Admissions |
| --- | --- |
| `Person` with `Patient`, `Doctor`, `Nurse`, `Admin` | `Patient` (no login) and `StaffMember` with a `Role`. What a role may do is decided in one policy class, not by which subclass shows which menu |
| `Section` → `Room` with a typed-in capacity | `Ward` → `Room` → `Bed`. A room's capacity is the beds that exist in it, and each bed can be taken out of service with a reason |
| `Admission` with `MedicalProcedure` copies | `Admission` with `ProcedureOrder`s that reference the catalogue. The catalogue/instance split was already in the original |
| `HospitalSystem` Singleton | Retired. Container-managed services and repositories give one instance per application without global state |
| `HospitalProxy` role checks | Spring Security method authorization (a framework proxy) plus record-level checks in the application layer, with the user taken from the session |
| `ReportTemplate` → `TextReport`, `XmlReport` | Kept as Template Method. Adds CSV, and XML is written with an escaping writer |
| Patient history strings | `audit_event` rows: who, what, when, which record |

## Integrity rules and where each is enforced

| Rule | Domain | Service (in the transaction) | Database |
| --- | --- | --- | --- |
| One active admission per patient | | patient row lock, then check | partial unique index |
| A bed holds one patient at a time | | bed row lock (`FOR UPDATE`, or `SKIP LOCKED` when choosing), then check | exclusion constraint on stay time ranges |
| Active admission has exactly one open stay; discharge closes it | `Admission` invariant | | deferred constraint trigger |
| Planned discharge today or later, within a year | yes | | check constraint (one-year bound) |
| No change to a discharged admission | yes | yes | trigger on procedure orders |
| Discharge only with no pending procedures | | yes | deferred constraint trigger |
| A procedure order closes once | yes | yes | check constraint on closing fields |
| Bed belongs to its room's ward; stay to its bed's ward | | | composite foreign keys |
| Concurrent edit of the same record | | optimistic version check | `version` column |
| Repeated command (double click, retry) | | idempotency key per user | `idempotency_record` primary key |
| Audit trail cannot be changed | | | trigger refusing UPDATE, DELETE, TRUNCATE |

*Stage 1* proved the bed-allocation locking against PostgreSQL 18
(`BedAllocationLockingTest`, [ADR 0003](adr/0003-bed-allocation-locking.md)).
*Stage 2* added the schema (`V2__hospital_core.sql`) and `SchemaConstraintsTest`,
which writes invalid data straight to PostgreSQL and checks each refusal.
*Stage 3* runs every service test on PostgreSQL, adds races for transfers,
discharges and mixed workloads, real database failures mid-operation, a
restart test and least-privilege checks. V3 makes procedure-order writes wait
for an in-progress discharge (`FOR SHARE` in the trigger).

## Time

- Event times (admitted, transferred, discharged, ordered, audit) are UTC
  instants in `timestamptz` columns, read and written as UTC. Nothing converts
  them for storage.
- Calendar rules ("planned discharge not in the past", "not born in the
  future") use the hospital's date: `ward-admissions.hospital.zone`
  (`HOSPITAL_ZONE`), default `Asia/Amman`, which is UTC+3 all year.
- Showing times in local time is the UI's job (Stage 4) and never changes
  stored values.
- The server clock ticks in microseconds, PostgreSQL's precision.

## Security model

- Staff sign in with username and password. Passwords are stored as bcrypt
  hashes behind Spring's delegating encoder.
- Server-side session (cookie, `HttpOnly`, `SameSite=Lax`, `Secure` in
  production), with the session ID rotated at login. CSRF protection uses the
  cookie-to-header pattern the SPA needs.
- Everything is denied unless a rule allows it. Role rules and record rules
  live together in `ClinicalAccessPolicy`
  ([ADR 0008](adr/0008-access-model.md)):
  - **Doctor:** sees patients on wards they are assigned to and patients they
    attend or attended. Admits; changes the plan, discharges and orders
    procedures for patients they attend or who are on their ward.
  - **Nurse:** sees patients currently on their wards, transfers them,
    carries out procedures, works from the ward worklist. Access ends when the
    patient leaves the ward.
  - **Administrator:** staff, wards, rooms, beds, the procedure catalogue and
    occupancy figures. No access to individual patients.
  - Any doctor or nurse can search patients by name or hospital number and
    register new ones. Search returns demographics only.
- Every view of a patient record and every refused attempt is written to the
  audit trail.
- The acting staff member always comes from the session. No request field can
  name the author of an action.
- Login attempts are rate-limited per account and per address.

*Stage 1:* deny-by-default chain, CSRF, session settings, security headers and
the password encoder, covered by `ApplicationStartupTest`. *Stage 4:* sign-in,
sessions in PostgreSQL, throttling, the proxy gate and the role matrix tested
through HTTP; the full design is in [security.md](security.md).

## Observability

Actuator health with liveness and readiness probes (only these are exposed).
Liveness never checks the database, so an outage does not get a healthy
process restarted; readiness includes the database.
Logs are structured as ECS JSON when `LOG_FORMAT=ecs`. Every request gets an
id (`X-Request-Id`, kept if the client sent a well-formed one), which appears in
the access log line, every log line written while handling it, and every error
response.
