# 7. Application core: plain-Java use cases over ports

Status: accepted (Stage 2)

## Context

The rules that matter most here (one patient per bed, one active admission per
patient, nothing recorded after discharge) all involve more than one record and
can be broken by two requests arriving together. They need to be checked in the
same transaction that writes the change, after the relevant rows are locked.
They also need to be testable without a web server or a database.

## Decision

- **Domain objects are immutable records.** `Admission`, `Bed`, `ProcedureOrder`,
  `Patient` and `StaffMember` check their own invariants and return a new value
  for every change. Rules that need other records live in the application
  services.
- **One service method per use case**, taking the acting staff id first. The id
  comes from the session (Stage 3), never from the request body.
  `UseCaseSupport.execute` loads that staff member inside the transaction and
  refuses deactivated accounts.
- **Ports for persistence.** Each feature declares its repository interface in
  `application`. The services never see JDBC or Spring. An ArchUnit rule
  enforces this.
- **Locks are part of the port contract.** Repositories expose `lock(...)`
  methods (`SELECT ... FOR UPDATE`) and `lockAnyFreeBed` (`FOR UPDATE SKIP
  LOCKED` with a re-check, ADR 3). Services take locks in one order (patient,
  admission, staff member, bed), which rules out lock-order deadlocks.
- **Optimistic versions for user edits.** Each command that changes an existing
  record names the version the user saw. A mismatch is `STALE_VERSION`: the user
  reloads instead of overwriting someone else's change.
- **Idempotency keys for actions.** Register, admit, transfer, discharge, order,
  complete and cancel take a client-generated key. The key is claimed in the
  same transaction as the change. A repeat with the same content returns the
  first result. A repeat with different content is `IDEMPOTENCY_KEY_REUSED`.
  A failed attempt rolls the claim back, so the key can be retried. Keys are
  per user and will be purged after a day.
- **Typed errors.** `ValidationException` (every field problem at once),
  `NotFoundException`, `BusinessRuleException` (one `BusinessRule` code each),
  `ConflictException` and `AccessDeniedException`. The web layer will map them
  to RFC 9457 problem responses with a stable `code`.
- **Audit in the same transaction.** Every change appends an `AuditEvent` before
  commit, so the trail can neither show a change that rolled back nor miss one
  that committed. Refused attempts are the exception: they are recorded in a
  transaction of their own after the rollback.
- **Server time only.** Admission, transfer, discharge and completion times
  come from the injected `Clock`. Dates the user chooses (planned discharge,
  date of birth) are checked against the hospital's local date.

## Consequences

- The service tests run against in-memory adapters (`src/test/.../support/memory`)
  that serialise transactions, roll back on failure and can inject a failure at
  any write. They show the services check rules inside the transaction and leave
  nothing behind when a step fails. They cannot show that the PostgreSQL
  adapters take the right row locks. That comes from the PostgreSQL tests
  (`BedAllocationLockingTest`, `SchemaConstraintsTest`) and, in Stage 3, from
  running the same service tests against the JDBC adapters.
  *Update, Stage 3:* that is now done and the in-memory adapters are gone; the
  service tests run on PostgreSQL only (ADR 9).
- Without the bed lock, concurrent inserts can deadlock inside the exclusion
  constraint's index (`SchemaConstraintsTest` shows it). Taking the lock first
  turns that into an orderly queue, so the lock is required, not an
  optimisation.
- Backdated entries (recording an admission that happened earlier) are not
  supported yet. They would need an explicit "recorded late" flow with its own
  audit detail.
