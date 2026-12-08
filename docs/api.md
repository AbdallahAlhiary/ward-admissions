# The HTTP API

All endpoints are under `/api/v1`. The browser reaches them on the site's own
origin, through the Pages Function described in [security.md](security.md#the-proxy).
The machine-readable contract is [`api/openapi.json`](api/openapi.json). It is
generated from the controllers by a test (`OpenApiSpecTest`), which fails if
the committed file no longer matches the code. The API does not serve it
itself.

## How it is built

Controllers are thin. Each one reads the request, calls one use case with the
signed-in staff member's id from the session, and turns the result into JSON.
Validation of shape (required fields, lengths, enum values) is done with Bean
Validation on the request records. Every rule about the data, and every
permission check, is in the use cases (`*/application`), which know nothing
about HTTP. So a check cannot be forgotten in one controller and present in
another, and the same rules are tested once at the service level and again
end to end.

```
browser ─▶ Pages Function ─▶ RequestLoggingFilter (request id, access log, last-resort errors)
                             ▶ ProxyGateFilter      (shared secret, client address, 64 KiB limit)
                             ▶ [demo] write limit
                             ▶ Spring Session (PostgreSQL) ─▶ Spring Security (CSRF, authentication)
                             ▶ SessionPolicyFilter  (absolute lifetime, forced password change)
                             ▶ controller ─▶ use case ─▶ JDBC adapters ─▶ PostgreSQL
```

## Conventions

- **JSON** in and out, `application/json`. Dates are ISO `yyyy-MM-dd`
  (hospital calendar), times are UTC instants.
- **Identity** is never taken from the request. There is no `actorId`,
  `staffId` or `role` field anywhere in a request body; extra fields are
  ignored (tested by `RecordBoundariesApiTest`).
- **CSRF.** `GET /api/v1/auth/csrf` sets the `__Host-XSRF-TOKEN` cookie; every
  POST, PUT and DELETE echoes it in `X-XSRF-TOKEN`.
- **Repeat-safe writes.** Creating a patient, admitting, transferring,
  discharging, ordering, completing and cancelling require an
  `Idempotency-Key` header (a UUID kept for retries). Repeating the request
  with the same key returns the first answer and changes nothing; the same key
  with a different body is refused (`IDEMPOTENCY_KEY_REUSED`). Keys belong to
  the user who sent them and are kept for 24 hours.
- **Optimistic concurrency.** Anything that changes an existing record takes
  the `expectedVersion` the client last read. If someone changed it since, the
  answer is 409 `STALE_VERSION` and the client reloads.
- **Created resources** answer 201 with a `Location` header and the id.
- **Request ids.** Every response has `X-Request-Id`; a well-formed id sent by
  the client is kept, so a support question can quote it. It is also in every
  error body and every log line.
- **Lists** are bounded. Patient search returns at most 20 matches. The audit
  trail is paged (`page`, `size` up to 100, `sort=asc|desc`) and filtered
  (`action`, `actorId`, `from`, `to`). Staff can be filtered by `role` and
  `active`, admissions by `wardId`. Reports take `from` and `to` (at most 366
  days) and `format`.
- **Caching.** Every API response is `Cache-Control: no-store`.

## Endpoints

"Care team" means a doctor or nurse on the patient's current ward, or the
attending doctor. The full role matrix, and what each role cannot do, is in
[security.md](security.md#role-matrix).

| Method and path | Who | What |
| --- | --- | --- |
| `GET /api/v1/auth/csrf` | anyone | Sets the CSRF cookie (204) |
| `POST /api/v1/auth/login` | anyone | Signs in; new session id and CSRF token |
| `POST /api/v1/auth/logout` | signed in | Ends the session on the server (204) |
| `GET /api/v1/auth/session` | anyone | Whether I am signed in, and who I am if so; never a 401 |
| `GET /api/v1/auth/me` | signed in | Who I am, my role and wards |
| `POST /api/v1/auth/password` | signed in | Change my password; ends my other sessions |
| `GET /api/v1/patients?q=` | doctors, nurses | Find by hospital number or name (demographics only) |
| `POST /api/v1/patients` | doctors, nurses | Register (duplicate check) |
| `GET /api/v1/patients/{id}` | care team | Full record (audited) |
| `GET /api/v1/patients/{id}/summary` | doctors, nurses | Name, hospital number, birth date and whether admitted: enough to admit a patient not yet in anyone's care |
| `PUT /api/v1/patients/{id}` | care team | Correct demographics |
| `POST /api/v1/admissions` | doctors | Admit to a ward (any free bed, or a chosen one) |
| `GET /api/v1/admissions?wardId=` | doctors, nurses | Active admissions on my wards and those I attend |
| `GET /api/v1/admissions/{id}` | care team | Admission with stays and procedures (audited) |
| `POST /api/v1/admissions/{id}/transfer` | care team | Move to another bed or ward |
| `PUT /api/v1/admissions/{id}/expected-discharge` | attending or ward doctor | Change the planned date |
| `PUT /api/v1/admissions/{id}/attending-doctor` | attending or ward doctor | Hand over |
| `POST /api/v1/admissions/{id}/discharge` | attending or ward doctor | Discharge (optionally cancelling pending procedures) |
| `POST /api/v1/admissions/{id}/procedure-orders` | attending or ward doctor | Order a procedure |
| `POST /api/v1/procedure-orders/{id}/complete` | care team | Record as done |
| `POST /api/v1/procedure-orders/{id}/cancel` | attending or ward doctor | Cancel |
| `GET /api/v1/worklist` | doctors, nurses | Pending procedures on my wards, most urgent first |
| `GET /api/v1/procedure-types` | everyone | The catalogue |
| `POST /api/v1/procedure-types` | admin | Define a type |
| `POST /api/v1/procedure-types/{code}/retire` | admin | Retire a type |
| `GET /api/v1/wards` | everyone | Wards with bed counts and occupancy |
| `POST /api/v1/wards` | admin | Create a ward |
| `GET /api/v1/wards/{id}/rooms` | everyone | Rooms |
| `POST /api/v1/wards/{id}/rooms` | admin | Add a room |
| `POST /api/v1/rooms/{id}/beds` | admin | Add a bed |
| `GET /api/v1/wards/{id}/beds` | everyone | Bed board; patient names only for those who may see the record |
| `POST /api/v1/beds/{id}/out-of-service` | admin, nurses on that ward | Take a free bed out of service |
| `POST /api/v1/beds/{id}/return-to-service` | admin, nurses on that ward | Bring it back |
| `GET /api/v1/staff?role=&active=` | admin | Staff accounts |
| `POST /api/v1/staff` | admin | Create an account (temporary password) |
| `POST /api/v1/staff/{id}/deactivate` | admin | Deactivate; ends their sessions |
| `POST /api/v1/staff/{id}/ward-assignments` | admin | Assign to a ward |
| `DELETE /api/v1/staff/{id}/ward-assignments/{wardId}?expectedVersion=` | admin | Unassign |
| `POST /api/v1/staff/{id}/password-reset` | admin | Set a temporary password; ends their sessions |
| `GET /api/v1/doctors` | everyone | Active doctors (to pick an attending doctor) |
| `GET /api/v1/reports/{name}?from=&to=&format=` | admin, doctors | Reports, as JSON, CSV, text or XML |
| `GET /api/v1/audit` | admin | Audit trail, with clinical details redacted |
| `GET /api/v1/demo` | anyone (demo only) | Demo accounts, never the password |
| `POST /api/v1/demo/reset` | admin (demo only) | Reset the demo, at most every 5 minutes |
| `GET /api/v1/health` | anyone | Whether the API and its database are ready; the app's first call, used to wait for a sleeping server |
| `GET /actuator/health/liveness`, `/readiness` | the host | Probes; the only paths open without the proxy secret |

That is 45 operations: 43 in the OpenAPI file (sign-out is a Spring Security
filter, described there by hand), plus the two demo endpoints, which exist
only in the demo profile.

## Reports

Computed from the stored data at the moment of the request, each in one SQL
statement so a report is one consistent snapshot. They contain counts,
durations and rates per ward, day or procedure type, never names or hospital
numbers. Every report carries notes that define its figures, and those notes
are part of every export.

| Name | What it shows |
| --- | --- |
| `occupancy` | Now: beds, occupied, out of service, available and occupancy % per ward |
| `admissions` | Admissions and discharges per hospital day in the period |
| `length-of-stay` | Discharges in the period: average, median and longest stay per ward, and overall |
| `procedures` | Ordered, completed, cancelled, still pending; completion %; median minutes from order to completion; completed after the due time |
| `outstanding-procedures` | Now: pending and overdue per ward and priority, earliest due time |
| `utilization` | Bed-days available and occupied, and utilisation %, per ward over the period |

A rate with nothing to divide by is left empty rather than shown as 0%.
Utilisation uses today's bed count for the whole period, because bed history
is not recorded; the report says so.

Exports: `format=csv` (RFC 4180, CRLF, text cells starting with `= + - @`,
tab or CR get a leading apostrophe so a spreadsheet does not run them),
`format=text` (aligned columns for printing), `format=xml` (written with the
JDK's streaming writer, which escapes markup; characters XML 1.0 cannot hold
are dropped). Files are named after the report and its period, or the
hospital date for a snapshot.

## Errors

Every error is an RFC 9457 problem (`application/problem+json`) with a stable
`code` for the client to act on, a `detail` written to be shown to the user,
and the `requestId`. Validation errors add `errors: [{field, message}]`. No
response ever contains a stack trace, SQL, a class name, a password, a session
id or the proxy secret; unexpected errors become a generic 500 and the cause
goes only to the log.

| Status | Codes | Meaning for the client |
| --- | --- | --- |
| 400 | `VALIDATION_FAILED` | Fix the fields listed in `errors` |
| 401 | `AUTHENTICATION_FAILED` | Wrong username or password, or the account is inactive: deliberately not told apart |
| 401 | `AUTHENTICATION_REQUIRED`, `SESSION_EXPIRED` | Sign in (again) |
| 403 | `ACCESS_DENIED` | Not allowed for this user or this record; audited |
| 403 | `PASSWORD_CHANGE_REQUIRED` | Change the temporary password first |
| 403 | `CSRF_TOKEN_INVALID` | Fetch a CSRF token and retry |
| 404 | `NOT_FOUND`, `PATIENT_NOT_FOUND`, `ADMISSION_NOT_FOUND` and the like | No such record or path |
| 405, 406, 415 | `METHOD_NOT_ALLOWED`, `NOT_ACCEPTABLE`, `UNSUPPORTED_MEDIA_TYPE` | Client bug |
| 409 | `STALE_VERSION` | Someone changed it; reload |
| 409 | `BUSY` (`Retry-After: 1`) | Contention; nothing was changed, retry |
| 409 | business rules: `BED_OCCUPIED`, `NO_FREE_BED`, `PATIENT_ALREADY_ADMITTED`, `POSSIBLE_DUPLICATE_PATIENT`, `PENDING_PROCEDURES`, `BED_NOT_IN_WARD`, `ATTENDING_MUST_BE_ACTIVE_DOCTOR`, `ACCOUNT_MANAGED_BY_ENVIRONMENT`, `DEMO_RESET_TOO_SOON` and the others in `BusinessRule` | Shown to the user as is |
| 413 | `CONTENT_TOO_LARGE` | Body over 64 KiB (from the API or the proxy) |
| 422 | `IDEMPOTENCY_KEY_REUSED` | Same key, different request: a client bug |
| 429 | `LOGIN_THROTTLED`, `DEMO_RATE_LIMITED` (`Retry-After`) | Wait |
| 500 | `INTERNAL_ERROR` | Quote the request id |
| 403, 404, 405 | `CROSS_SITE_REQUEST`, `NOT_FOUND`, `METHOD_NOT_ALLOWED` (from the proxy) | Refused before reaching the API |
| 502, 504 | `UPSTREAM_UNAVAILABLE`, `UPSTREAM_TIMEOUT`, `UPSTREAM_REDIRECT` (from the proxy) | The API is asleep or down; retry |
| 503 | `STORAGE_UNAVAILABLE` (`Retry-After: 5`) | The database is unreachable; nothing was changed |
| 503 | `PROXY_NOT_CONFIGURED` (from the proxy) | Deployment error |
