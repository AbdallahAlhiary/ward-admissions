# 3. Bed allocation: row locks plus partial unique indexes

Status: accepted, 2026-12-07

## Context

Two doctors can try to admit patients to the last free bed at the same moment,
and the same patient can be submitted twice. The original kept bed occupancy as
a list inside `Room`, so nothing stopped a double booking.

## Decision

1. Occupancy is derived from active admissions. Beds do not store an occupied
   flag that could drift.
2. The admit transaction selects a candidate bed in the requested section with
   `SELECT ... FOR UPDATE OF bed SKIP LOCKED LIMIT 1`. Concurrent requests skip
   beds that another transaction is taking, instead of waiting on them.
3. After taking the lock it checks again, in a new statement, that the bed has
   no active admission. If the bed is occupied it moves on to the next
   candidate. This step was added after the first version of the test failed
   (see below).
4. Two partial unique indexes on `admission` (`bed_id` and `patient_id`,
   `WHERE status = 'ACTIVE'`) make a double booking impossible even if a code
   path skips the lock. A unique violation maps to a 409 response.

## What the test found

Without step 3, one run in the first batch returned a unique-index error to a
request even though nine other beds were free. Under READ COMMITTED the
candidate query evaluates `NOT EXISTS` against the snapshot taken when the
statement started. A transaction can therefore lock a bed just after another
transaction committed an admission to it, still see the bed as free, and fail
on insert. The index prevented a double booking, as designed, but the request
failed when it should have taken another bed. The re-check makes the result
deterministic. The contention tests now repeat 25 times per run so that a race
like this one shows up.

## Evidence

`BedAllocationLockingTest` runs against PostgreSQL 18 with 24 simultaneous
requests (the first two cases repeated 25 times each):

- one free bed → exactly 1 admission, 23 "no free bed" answers;
- ten free beds → 10 admissions on 10 different beds;
- no lock, all requests aimed at one bed → the index rejects 23 of 24;
- the same patient on two beds → one active admission;
- out-of-service beds are never chosen, and discharge releases the bed.

## Consequences

- Correctness doesn't depend on the isolation level or on every caller
  remembering the lock.
- Choosing a specific bed (rather than any bed in a section) uses the same
  index as the backstop, with `FOR UPDATE NOWAIT` on that bed row.
