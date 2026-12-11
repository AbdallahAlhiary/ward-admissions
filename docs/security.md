# Security design

How staff sign in, what each role can do, how the API is kept behind its
proxy, and the decisions behind it. The reasoning for the overall shape is in
[ADR 4](adr/0004-session-authentication.md), [ADR 8](adr/0008-access-model.md)
and [ADR 10](adr/0010-same-origin-api-and-sessions.md); this page describes
what is built.

This is a portfolio project on fictional data. Nothing here is a claim of
compliance with any healthcare or data-protection standard.

## Sign-in and sessions

- **Sessions on the server.** Signing in (`POST /api/v1/auth/login`, JSON)
  creates a session stored in PostgreSQL by Spring Session JDBC. It survives
  restarts and a sleeping host. The browser holds only an opaque id in
  `__Host-WARDSESSION`: `Secure`, `HttpOnly`, `SameSite=Lax`, `Path=/`, no
  `Domain`. The `__Host-` prefix makes browsers refuse the cookie unless it is
  bound to the exact host. The API refuses to start if that name is combined
  with non-secure cookies.
- **Fixation.** The session id changes at sign-in and after a password change,
  and the CSRF token is replaced at the same moment, so values seen before
  sign-in are worthless after it.
- **Lifetime.** 30 minutes idle; 12 hours absolute however active, checked on
  every request (`SessionPolicyFilter`), after which the session is deleted
  and the client gets 401 `SESSION_EXPIRED`. Expiry by the absolute limit is
  audited.
- **Sign-out** deletes the session row and clears the cookie (204).
- **Deactivation** and **password reset** delete every session of that account
  in the same transaction. Every use case also reloads the acting staff member
  from the database, so a role change, a removed ward or a deactivation takes
  effect on the next request whatever the session says.
- **The principal** holds only the staff id, username, role and the
  "must change password" flag. Permissions are never read from it: the use
  cases load the staff member and decide.

## CSRF

Spring Security's single-page-app support: the token is in the
`__Host-XSRF-TOKEN` cookie (`Secure`, `SameSite=Strict`, readable by the
page's script) and must come back in `X-XSRF-TOKEN` on every POST, PUT and
DELETE, sign-in included. The server compares the header with the cookie and
with the masked value it issued. `SameSite=Lax` on the session cookie and the
proxy's same-origin check on writes are further layers, not replacements.

## Passwords

- bcrypt through Spring's delegating encoder (the hash records its algorithm,
  so a later change of algorithm needs no migration). Hashes live only in
  `staff_credential`, read by one adapter.
- Policy: 12 to 64 characters, at most 72 bytes (bcrypt's limit, so nothing is
  silently ignored), no control characters, at least 4 different characters,
  not containing the username.
- A password set by an administrator (new account or reset) is temporary.
  Until its owner replaces it, every request except `me`, `password`,
  `logout` and `csrf` gets 403 `PASSWORD_CHANGE_REQUIRED`.
- Changing your own password needs the current one, and ends your other
  sessions. An administrator cannot reset their own password that way.
- Sign-in for an unknown user is checked against a dummy hash, so timing does
  not reveal which usernames exist. Hashing runs outside any database
  transaction, so slow hashes do not hold connections.

## Sign-in abuse

Counted in PostgreSQL (`login_throttle`), so limits hold across restarts and
instances. Fixed 15-minute windows:

| Key | Limit |
| --- | --- |
| username + client address | 5 failures |
| username, from anywhere | 20 failures |
| client address, across usernames | 50 failures |

The attempt is counted before the password is checked, so parallel guesses
cannot all get in under the limit (tested with 30 at once). Past a limit the
answer is 429 `LOGIN_THROTTLED` with `Retry-After`, even for the right
password. A successful sign-in clears the username's counters. Keys are SHA-256
hashes: what was typed is never stored. There is no permanent lock, because a
lock only an administrator can lift lets anyone lock a colleague out by
guessing.

The client address is the one the proxy vouched for (see below). Headers like
`X-Forwarded-For` from the client are ignored (tested).

Every failure looks the same to the client: 401 `AUTHENTICATION_FAILED`. The
audit trail records why (unknown user, wrong password, inactive account, no
password set) with an anonymous actor.

## What is audited

`LOGIN_SUCCEEDED`, `LOGIN_FAILED`, `LOGIN_THROTTLED`, `LOGOUT`,
`SESSION_EXPIRED`, `PASSWORD_CHANGED`, `PASSWORD_RESET`, `DEMO_RESET`, every
`ACCESS_DENIED`, every change to clinical and administrative data, and every
time a patient record is opened (`PATIENT_RECORD_VIEWED`). The audit table is
append-only for the application's database role.

Sign-in events record the client address. The public demo leaves it out of what
the administrator is shown, because there anyone can be the administrator.

## Role matrix

Every row is tested through HTTP against five users
(`AuthorizationMatrixApiTest`, 33 operations): the administrator; Dr Haddad,
attending the patient and on the patient's ward; Dr Nasser, a doctor with no
ward and no relation to the patient; a nurse on the patient's ward; and a
nurse on another ward. "Denied" means 403 `ACCESS_DENIED`, nothing changed and
the refusal audited.

| Operation | Admin | Attending / ward doctor | Other doctor | Ward nurse | Other nurse |
| --- | --- | --- | --- | --- | --- |
| Search patients, register a patient, read a demographic summary | no | yes | yes | yes | yes |
| Open or correct a patient's record | no | yes | no | yes | no |
| Admit | no | yes | yes | no | no |
| List my active patients, worklist | no | yes | yes | yes | yes |
| Admission details | no | yes | no | yes | no |
| Transfer | no | yes | no | yes | no |
| Change planned discharge, attending doctor; discharge | no | yes | no | no | no |
| Order or cancel a procedure | no | yes | no | no | no |
| Complete a procedure | no | yes | no | yes | no |
| Procedure catalogue, ward occupancy, bed board, rooms, doctor list | yes | yes | yes | yes | yes |
| Define or retire procedure types | yes | no | no | no | no |
| Create wards, rooms, beds | yes | no | no | no | no |
| Take a bed out of service or back | yes | no | no | yes | no |
| Staff: list, create, assign, deactivate, reset password | yes | no | no | no | no |
| Reports | yes | yes | yes | no | no |
| Audit trail | yes | no | no | no | no |

Notes:

- The administrator runs the hospital but never sees a patient's history. On
  the bed board they see which beds are occupied, not by whom. In the audit
  trail, events about patients, admissions and procedure orders are listed
  with the subject id and details removed (`redacted: true`). Reports contain
  only counts and rates.
- A nurse's access follows the patient's current ward: after a transfer, the
  old ward's nurses lose access and the new ward's gain it. A doctor keeps
  read access to patients they attended.
- Patient search returns demographics only (name, hospital number, date of
  birth), because staff must be able to find a patient before admitting them.
- Nurses do not run reports: their views are the worklist and the bed board.

## Record boundaries

`RecordBoundariesApiTest` and `AuthorizationMatrixApiTest` try what a curious
user with the browser's developer tools would try:

- Ids from another ward in the URL (patient, admission, procedure order):
  403, nothing changed, nothing about the patient in the answer.
- Ids of the wrong kind, or of nothing: 404. Malformed ids: 400.
- `actorId`, `staffId`, `registeredBy`, `role` added to a body, or `X-User-Id`
  / `X-Role` headers: ignored; the audit shows the real user.
- A bed from another ward with a ward id, a nurse or administrator as
  attending doctor: refused by the rules.
- Another user's idempotency key: treated as a new request of their own,
  never answered with the first user's result.

A refused record answers 403 rather than 404. Ids are random UUIDs, so
probing for existence is not practical, and 403 is what gets audited.

## The proxy

```
browser ──https──▶ <app>.pages.dev
                    ├─ /*        static files (free, never calls a Function)
                    └─ /api/*    Pages Function ──https──▶ API on Render ──▶ PostgreSQL
                                 + X-Ward-Proxy-Auth: <secret>
                                 + X-Ward-Client-IP:  <CF-Connecting-IP>
```

The browser only ever talks to the Pages host, so the session cookie is
first-party and host-only, which works in browsers that block third-party
cookies. `pages.dev` and `onrender.com` are both public suffixes, so the API
host could never share a cookie with the site anyway.

**The Function** (`frontend/functions/api/[[path]].ts`, logic in
`frontend/proxy/apiProxy.ts`, 16 unit tests):

- calls one configured origin (`API_ORIGIN`, https; plain http only for
  loopback in local tests), only for paths matching `/api/v1/...` with no dot
  segments or encoded characters, and only GET, HEAD, POST, PUT, DELETE;
- forwards `Accept`, `Content-Type`, `Idempotency-Key`, `X-XSRF-TOKEN`,
  `X-Request-Id` and the API's own two cookies, and nothing else; adds the
  secret and the client address Cloudflare saw;
- refuses writes whose `Sec-Fetch-Site` is not `same-origin` or whose `Origin`
  is another site, before reading the body; refuses bodies over 64 KiB;
- does not follow redirects, and turns one into 502;
- passes back only `Content-Type`, `Content-Disposition`, `Retry-After`,
  `X-Request-Id`, `Location` (201 only, `/api/v1/...` only) and the API's own
  `Set-Cookie` headers without a `Domain` attribute; adds `no-store`,
  `nosniff`, `no-referrer` and a CSP that allows nothing; never adds CORS
  headers;
- answers its own errors as problem JSON without naming the API host;
- `public/_routes.json` limits the Function to `/api/*`, so static files do
  not count against the quota.

**The API** (`ProxyGateFilter`, first after request logging):

- every path except `/actuator/health/**` needs `X-Ward-Proxy-Auth` equal to
  `PROXY_SHARED_SECRET` (at least 32 characters; compared as SHA-256 digests in
  constant time). Without it the answer is 404 with an empty problem, so the
  direct Render URL looks like nothing is there. A stolen session cookie is
  useless there (tested).
- The client address used for sign-in throttling is read from
  `X-Ward-Client-IP` only when the secret matched, and only if it looks like
  an IP address.
- The API refuses to start if the secret is required but missing or short.

**Limits that matter on the free plans** (checked in Cloudflare's
documentation on 2026-12-08):

- Function calls count as Workers requests: 100,000 a day, reset at midnight
  UTC. Past that, `/api` fails with Cloudflare error 1027 until the reset
  while the static site keeps loading. Opening a screen in the app makes a few
  calls, and a live view open on screen refreshes once a minute (about 1,440
  calls a day per open tab). That is far above demo traffic, but it is a hard
  ceiling.
- 10 ms of CPU per request. The proxy does almost no work; waiting for Render
  does not count. The upstream timeout is 90 s, so a sleeping Render service
  has time to wake.
- 128 MB per isolate, 50 subrequests per call (the proxy makes one).

**Browsers.** `scripts/proxy-e2e.sh` builds the app, serves it with the
Function in `wrangler pages dev` over HTTPS on `ward-admissions.test` (a
production-like hostname, so the real `__Host-` cookie names and the Secure
flag are in use), runs the API in the demo profile behind it, and drives
Chromium, Firefox and WebKit through it. All 11 tests pass in all three:

- the session and CSRF cookies are `Secure` and host-only, the session
  cookie is also `HttpOnly` and `SameSite=Lax`, and neither value appears in
  web storage;
- deep links survive a reload, and only `/api/v1/...` reaches the API;
- sign-out ends the session on the server; an expired session (aged past
  the 12-hour limit in the database) sends the next action to the sign-in
  page;
- a write with a forged CSRF token gets 403 and the app recovers with a
  fresh token; a nurse opening the audit trail gets the API's 403 unchanged;
- a write with a cross-site `Origin` is refused by the Function itself
  (`CROSS_SITE_REQUEST`) and never reaches the API;
- API answers carry `Cache-Control: no-store` and no CORS headers (that a
  redirect from the API becomes a 502 is covered by the unit tests);
- calling the API directly, even with a valid session cookie, gets 404;
- the site's pages carry the Content Security Policy from `public/_headers`
  (no inline scripts, no framing, `connect-src 'self'`) and are not cached
  long-term, while hashed assets are cached as immutable.

The same checks passed on the live site on 11 December 2026. WebKit in
Playwright is not Safari, so real Safari on iOS and macOS is still unchecked. Running Firefox and WebKit needed Playwright's
Docker image (`PLAYWRIGHT_IMAGE`), because their browser builds could not be
downloaded directly in the build environment.

## Logging

One access-log line per request: method, path without the query string,
status, duration, request id and the staff id if signed in. Never logged:
passwords, session ids, CSRF tokens, the proxy secret, request or response
bodies, query strings (they can hold patient names from a search). A test
signs in, changes a password and sends the proxy secret, then checks that
none of those values appear in the captured log. `LOG_FORMAT=ecs` switches to
structured JSON logs.

## Decisions and trade-offs

| Decision | Why | Cost |
| --- | --- | --- |
| Sessions in PostgreSQL, not tokens | Revocable at once (sign-out, deactivation); nothing readable by script | A database read per request |
| Same-origin proxy, not CORS | Works with third-party cookies blocked; no credentialed CORS | One hop; a daily request ceiling |
| Shared secret between proxy and API | Render's free plan has no private networking | The secret must be rotated in two places |
| 404 for requests without the secret | The API is not discoverable directly | Misconfiguration looks like a missing route; the health probe tells them apart |
| Throttle windows, no permanent lock | Guessing cannot lock a colleague out | A slow, distributed guesser gets 20 tries per 15 minutes per account |
| 403 for refused records | Audited; UUIDs make probing pointless | Reveals that the id exists, to someone already signed in |
| Authorization in the use cases | One place; every entry point gets it | Controllers cannot express it declaratively |
| Admin sees no patient data | Least privilege for an operations role | Admins need a clinician to look anything up |
| springdoc in tests only | The deployed API does not describe itself to strangers | The contract lives in the repository |

## Known gaps

- No multi-factor sign-in, and no "forgot password" flow: an administrator
  resets passwords.
- The demo write limit is per instance and in memory.
- Sessions are not bound to a client address or device.
- The temporary password is hashed before the administrator check runs. That
  costs an unauthorised caller some CPU on the server, not access.
- Real Safari (as opposed to Playwright's WebKit) not yet tested (see above).
