# 2. Explicit SQL with JdbcClient instead of JPA

Status: accepted, 2026-12-07

## Context

The rules that matter most are enforced with PostgreSQL features: partial
unique indexes, check constraints, `FOR UPDATE SKIP LOCKED` and aggregate
report queries. The service also has to start quickly on a small CPU.

## Decision

Use Spring's `JdbcClient` with hand-written SQL in repository adapters.
Repositories map rows to domain objects explicitly. The domain stays free of
persistence annotations. Optimistic locking uses a `version` column checked in
the `UPDATE ... WHERE version = ?`.

## Consequences

- Every query that touches locking or reporting is visible and reviewable.
- No Hibernate start-up cost (entity scanning, proxies), which helps the
  cold-start budget.
- More mapping code to write and test. Repository tests run against real
  PostgreSQL with Testcontainers, never an in-memory substitute.
