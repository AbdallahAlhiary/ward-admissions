# Architecture

Ward Admissions is a modular monolith: one Spring Boot service, one PostgreSQL
database and one React single-page app. The scope is admissions and ward
operations for a single hospital. Patients, beds, admissions, procedure orders,
staff and the audit trail live there. Clinical records, pharmacy and billing
do not.

This document describes the target system. The sections marked *Stage 1* say
what exists today.

## Runtime

```
Browser (React + TypeScript, static files)
   |  HTTPS, session cookie + XSRF-TOKEN header
   v
Spring Boot API (Java 25)
   |  JDBC, pool of 5
   v
PostgreSQL 18 (Flyway-managed schema)
```

In the hosted demo the static files are served from Cloudflare Pages, the API
from a Render free web service and the database from Neon's free tier (see
[ADR 0005](adr/0005-free-hosting-topology.md)). Locally, `compose.yaml` runs
PostgreSQL and, with the `full` profile, the API image.

## Code layout

The backend is organised by feature, each split into the same four layers:

```
io.github.abdallahalhiary.wardadmissions
  patient/      registration, search, demographics, duplicate detection
  ward/         sections, rooms, beds, bed availability
  admission/    admit, transfer, extend, discharge
  procedure/    catalogue, orders, nurse worklist
  staff/        accounts, roles, section assignments
  audit/        append-only activity log
  reporting/    occupancy, length of stay, procedure turnaround, exports
  demo/         fictional seed data and the scheduled reset
  platform/     security, time, error handling, configuration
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
controller, fails the build. *Stage 1:* the rules and the `platform` package
exist. The feature packages arrive from Stage 2.

## How the original design carries over

| Smart Care (2025/26) | Ward Admissions |
| --- | --- |
| `Person` with `Patient`, `Doctor`, `Nurse`, `Admin` | `Patient` (no login) and `StaffMember` with a `Role`. A sealed `Residency` type (`Citizen` / `Resident`) replaces four nullable strings |
| `Section` → `Room` | `Section` → `Room` → `Bed`. Capacity is limited to 1, 2 or 4 and generates the beds |
| `Admission` with `MedicalProcedure` copies | `Admission` with `ProcedureOrder`s that reference the catalogue. The catalogue/instance split was already in the original |
| `HospitalSystem` Singleton | Retired. Container-managed services and repositories give one instance per application without global state |
| `HospitalProxy` role checks | Spring Security method authorization (a framework proxy) plus record-level checks in the application layer, with the user taken from the session |
| `ReportTemplate` → `TextReport`, `XmlReport` | Kept as Template Method. Adds CSV, and XML is written with an escaping writer |
| Patient history strings | `audit_event` rows: who, what, when, which record |

## Integrity rules and where each is enforced

| Rule | Domain | Service | Database |
| --- | --- | --- | --- |
| One active admission per patient | yes | yes | partial unique index |
| One active admission per bed | yes | lock (`FOR UPDATE SKIP LOCKED`) | partial unique index |
| Planned discharge on or after admission | yes | | check constraint |
| Room capacity is 1, 2 or 4 | yes | | check constraint |
| No changes to a discharged admission | yes | yes | |
| A procedure order completes once, by a nurse | yes | yes | check constraint on completed fields |
| Concurrent edit of the same admission | | optimistic version check | `version` column |
| Double-submitted commands | | idempotency key per request | unique key table |

*Stage 1:* the bed-allocation design is proven against PostgreSQL 18 in
`BedAllocationLockingTest`, with 24 simultaneous requests for the last free
bed (see [ADR 0003](adr/0003-bed-allocation-locking.md)).

## Security model

- Staff sign in with username and password. Passwords are stored as bcrypt
  hashes behind Spring's delegating encoder.
- Server-side session (cookie, `HttpOnly`, `SameSite=Lax`, `Secure` in
  production), with the session ID rotated at login. CSRF protection uses the
  cookie-to-header pattern the SPA needs.
- Everything is denied unless a rule allows it. Role rules use method security,
  and record rules use the staff member's section assignments:
  - **Doctor:** patients and admissions in their sections, plus admissions they
    attend. Admits, transfers, extends, discharges, orders procedures.
  - **Nurse:** admissions in their sections. Registers and updates patients,
    completes procedure orders.
  - **Administrator:** staff, sections, rooms, beds, the procedure catalogue,
    settings and aggregate reports. No access to individual clinical records.
- The acting staff member always comes from the session. No request field can
  name the author of an action.
- Login attempts are rate-limited per account and per address.

*Stage 1:* deny-by-default chain, CSRF, session settings, security headers and
the password encoder, covered by `ApplicationStartupTest`.

## Observability

Actuator health with liveness and readiness probes (only these are exposed).
Logs are structured as ECS JSON when `LOG_FORMAT=ecs`.
