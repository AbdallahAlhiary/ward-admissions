# 11. A resettable public demo on fictional data

Status: accepted (Stage 4; live since 11 December 2026)

## Context

The project is meant to be shown to people who will not create accounts. A
visitor needs to sign in as an administrator, a doctor and a nurse, see a
ward with history in it, and be free to change things. At the same time:

- the database is a free tier, so it must not grow without bound;
- one visitor must not be able to lock the others out (change the shared
  password, deactivate the demo nurse);
- nothing real may ever be in it, and nothing in the demo may weaken a real
  deployment.

## Decision

A `demo` Spring profile, off by default.

- **Accounts.** `demo.admin`, `demo.doctor` and `demo.nurse` share one
  password from `DEMO_PASSWORD`, which must pass the normal password policy.
  They are marked `system_managed`: their password cannot be changed or reset
  and they cannot be deactivated (`ACCOUNT_MANAGED_BY_ENVIRONMENT`). The
  password is public by design, so the sign-in page will show it. The API's
  `GET /api/v1/demo` lists the accounts but never returns the password.
- **Data.** Two wards, 20 beds (one out of service), eight procedure types,
  32 invented patients with no phone numbers, addresses or identity numbers,
  and two weeks of admissions, transfers, procedures and discharges. The
  seeder drives the ordinary use cases with a clock it moves through the past,
  so the history obeys every rule and is audited like real use. A fixed random
  seed makes each reset produce the same pattern relative to "now": some
  patients waiting, some overdue procedures, enough discharges for the
  reports.
- **Reset.** Every six hours (`DEMO_RESET_CRON`, hospital time), on startup if
  the database is empty or the last reset in the audit trail is more than six
  hours old (`DEMO_MAX_AGE`; a free host that puts the service to sleep skips
  the scheduled runs, so the next visitor would otherwise find days-old data),
  and on request by the demo administrator, at most
  every 5 minutes. A reset empties every table and seeds again **in one
  transaction**, so visitors see the old state or the new, never a mix. It
  ends every session, because the accounts are recreated.
- **How the wipe is allowed.** The application role cannot delete clinical
  rows or the audit trail, and that should stay true. The wipe is a
  `security definer` function, `demo_reset()`, owned by the schema owner and
  installed by a repeatable migration in a separate Flyway location
  (`db/demo`) that only the demo profile reads. A real deployment never has
  the function. The function also refuses to run unless the `demo.enabled`
  marker that the same migration writes is present, and takes an advisory
  lock so two resets cannot interleave. A demo database cannot be started
  without the demo profile either: Flyway refuses an applied migration it
  cannot find.
- **Abuse limits.** On top of the sign-in throttling and the 64 KiB body limit
  that apply everywhere: at most 30 state-changing requests per minute per
  client address (`DEMO_RATE_LIMITED`, 429, `Retry-After`). The count is in
  memory, which is enough for the single instance a demo runs as.

## Consequences

- Anything a visitor does lasts at most six hours.
- A visitor who is signed in when the reset runs is signed out and must sign
  in again. The UI should say so.
- Startup in the demo profile takes 3 to 5 s longer the first time, while the
  history is seeded (`measurements/stage4.md`).
- A non-demo deployment gets its first administrator from
  `BOOTSTRAP_ADMIN_USERNAME` and `BOOTSTRAP_ADMIN_PASSWORD` instead, with a
  temporary password that must be changed at first sign-in.
