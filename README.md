# Ward Admissions

Admissions and ward operations for a single hospital: patient registration, a
bed board, admit / transfer / extend / discharge, procedure orders with a nurse
worklist, staff administration and operational reports. Java 25 and Spring Boot
on the server, PostgreSQL for storage, React and TypeScript in the browser.

> **Status:** early development. Stage 1 (foundation and hosting feasibility)
> is done; none of the hospital workflows are implemented yet. This README
> describes what exists now and is rewritten as features land.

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
- Architecture rules (ArchUnit) that keep the domain free of framework code.
- A concurrency test proving the bed-allocation design on real PostgreSQL:
  24 simultaneous requests for the last free bed produce exactly one admission.
- React + TypeScript shell with unit tests (Vitest) and a browser test
  (Playwright).
- Two container images, a JVM image with a JDK AOT cache and a GraalVM native
  image, measured for startup, memory, load and database outages under
  free-tier limits ([`measurements/`](measurements),
  [ADR 0005](docs/adr/0005-free-hosting-topology.md)).

## Running it

Requirements: JDK 25 (Gradle downloads it if missing), Docker, Node 22.

```sh
./gradlew check                    # legacy + backend tests (uses Docker for PostgreSQL)
docker compose up -d postgres      # local database on :5432
./gradlew :backend:bootRun         # API on :8080
cd frontend && npm ci && npm run dev   # UI on :5173, proxies /api and /actuator
```

## Repository layout

```
backend/            Spring Boot API
frontend/           React + TypeScript app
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
