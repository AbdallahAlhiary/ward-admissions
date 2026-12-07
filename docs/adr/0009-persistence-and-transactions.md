# 9. PostgreSQL persistence, transactions and database privileges

Status: accepted (Stage 3)

## Context

Stage 2 defined the rules and the repository ports and tested them over an
in-memory double. Stage 3 replaces the double with PostgreSQL. The rules that
matter (one active admission per patient, one patient per bed, nothing recorded
after discharge) are races between transactions, so they must be proven on the
real database with real locks, not on a double that serialises everything.

## Decision

**One implementation per port, all JDBC.** Each feature has an
`infrastructure/Jdbc...` adapter built on Spring's `JdbcClient`. Every value is
a bound parameter; no SQL is assembled from input (the name search passes its
words as a `text[]` parameter and escapes `%`, `_` and `\` for `LIKE`).
`CoreConfiguration` is the only class that knows both the services and the
adapters. The in-memory double was deleted: the service tests now run on
PostgreSQL, so there is a single source of truth in tests as in production.

**Transactions.** `SpringTransactionRunner` runs each use case as one READ
COMMITTED transaction (`PROPAGATION_REQUIRED`), rolling back on any exception.
Isolation comes from explicit row locks, taken in one order: patient,
admission, staff member, bed. Bed allocation uses `FOR UPDATE SKIP LOCKED` plus
a re-check after locking (ADR 3). Optimistic `version` columns catch edits
based on stale reads. We chose READ COMMITTED plus locks over SERIALIZABLE
because every invariant here has an obvious row to lock, and serialization
failures would need a retry loop around every use case.

**Deadlocks are bugs, not something to retry.** No use case retries
automatically. A deadlock (40P01), serialization failure (40001), lock timeout
(55P03) or statement timeout (57014) becomes `ConflictException(BUSY)`, which
the client may retry. The concurrency tests fail if any outcome is `BUSY`, so a
lock-order mistake shows up as a failing test. The mixed-workload test runs
admissions, cross-ward transfers, discharges and procedure orders on
overlapping records at once, and repeats this five times per run.

**Session limits on every connection** (`connection-init-sql`):
`lock_timeout 5s`, `statement_timeout 15s`,
`idle_in_transaction_session_timeout 30s`, `timezone UTC`. A stuck request
fails in seconds instead of holding a pool connection indefinitely.

**Constraints back the services.** The services check every rule before
writing. The schema refuses the same states regardless: partial unique index
(one active admission), exclusion constraint (overlapping stays on one bed),
deferred consistency trigger (stays and status agree at commit), checks on
lifecycle columns, an append-only audit table, and from V3 a procedure-order
trigger that takes `FOR SHARE` on the admission. That last one means an order
written concurrently with a discharge waits for the discharge and then sees
it, instead of trusting a stale snapshot. `PostgresErrors` maps the constraints
that back a rule to the same `BusinessRule` code the service would have given.

**Error translation.** Lost connections, pool timeouts and 08xxx/57P0x/53300
become `StorageUnavailableException` (`STORAGE_UNAVAILABLE`). Other unexpected
SQL errors pass through as internal errors; their SQL text never reaches a
client message.

**Privilege separation (V3).** Migrations run as the schema owner. The
application pool connects as a login role inside `ward_app`, which has:

- `SELECT, INSERT, UPDATE` on clinical and reference tables, and no `DELETE`;
- `SELECT, INSERT` only on `audit_event` (append-only triggers as well);
- `DELETE` only on `staff_ward` (assignments replaced as a set) and
  `idempotency_record` (hourly purge of keys older than 24 h);
- no DDL, no `TRUNCATE`, and no role or database creation.

Spring Boot keeps the two credentials apart: `DATABASE_USERNAME` /
`DATABASE_PASSWORD` for the pool, and `SPRING_FLYWAY_USER` /
`SPRING_FLYWAY_PASSWORD` for Flyway at startup. Every service test connects as
such a role, which shows the grants are enough. `DatabasePrivilegesTest`
shows they are no more than that.

**Time.** Event times are `timestamptz`, written and read as UTC
`OffsetDateTime`. The hospital zone (default `Asia/Amman`, setting
`ward-admissions.hospital.zone`) is used only for calendar rules. The
production clock ticks in microseconds to match PostgreSQL, so a reloaded
record equals the one that was written.

**Audit order.** `audit_event.seq` (identity) orders events written in the same
transaction, which share a timestamp.

## Consequences

- The full service suite takes about 40 s on PostgreSQL, compared with a few
  seconds in memory. That is the cost of testing the real thing.
- New tables need explicit grants in their migration. A test fails if a table
  is not readable by `ward_app`.
- `ward_app` is a cluster-wide role name. On a shared PostgreSQL server another
  application must not use the same name.
- The app role can still read `staff_member.password_hash`. Only the Stage 4
  login query may select it. That is a code-review rule, not a database
  guarantee; column privileges could enforce it if a separate auth role is
  added later.
