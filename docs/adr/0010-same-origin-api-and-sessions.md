# 10. Same-origin API through the Pages domain; server-side sessions

Status: accepted; implemented in Stage 4 and live since 11 December 2026. Changes from the proposal are listed at the end.

## Context

ADR 4 chose server-side sessions in an `HttpOnly` cookie with CSRF protection.
ADR 5 puts the React app on Cloudflare Pages and the API on Render. Facts
checked on 2026-12-07:

- `pages.dev` and `onrender.com` are both on the Public Suffix List (checked in
  the list itself). So `ward-admissions.pages.dev` and
  `ward-admissions-api.onrender.com` are **different sites**, not just
  different origins. Render's own support forum says the same about
  `onrender.com` subdomains.
- A session cookie set by the Render host would therefore be a third-party
  cookie for the app. It would need `SameSite=None`. Safari and Firefox block
  third-party cookies by default. Chrome still allows them as of April 2025,
  when Google dropped its phase-out plan, but users can turn them off.
  A cross-site cookie design would fail for a large share of users, and for
  every user who tightens their settings.
- Cloudflare Pages Functions on the free plan count toward the Workers free
  quota of 100,000 requests a day. Static assets stay free and unlimited if
  Functions are not invoked for them. CPU time is 10 ms per request, and time
  spent waiting on `fetch()` does not count. There is no wall-clock limit
  while the client stays connected, and up to 6 outgoing connections can wait
  at once.

## Options considered

1. **Cross-site cookie (`SameSite=None; Secure`) plus CORS with credentials.**
   Rejected: blocked by default in Safari and Firefox, and it needs CORS to
   trust another site with credentialed requests.
2. **Bearer token in `localStorage`.** Rejected: any injected script can read
   it, and the server cannot revoke it without extra machinery. Excluded by
   the brief.
3. **Partitioned cookies (CHIPS) on the API.** Rejected as the main mechanism:
   it still relies on third-party cookie handling that varies by browser.
4. **Custom domain for both (`app.example.org` + `api.example.org`).** Sound
   and simple: same site, `SameSite=Lax` works. It needs a domain, which costs
   money yearly, so it is the upgrade path, not the default.
5. **Same origin through a Pages Function proxy.** Chosen.

## Decision

**Topology.** The browser only ever talks to `https://<app>.pages.dev`.

- `/*`: static React build, served by Pages. Free, unlimited, never sleeps.
- `/api/*`: a Pages Function (`functions/api/[[path]].ts`). It forwards the
  request to the Render service and streams the response back. `_routes.json`
  restricts Functions to `/api/*`, so static files never use the quota.

The proxy forwards method, path, query, body, `Cookie`, `Content-Type`,
`Accept` and `X-XSRF-TOKEN`. It drops every other client header. It adds:

- `X-Forwarded-For`, set from `CF-Connecting-IP`, for login rate limiting;
- `X-Forwarded-Proto: https`;
- `X-Proxy-Auth`: a secret held in Pages and Render environment variables.

It returns every `Set-Cookie` header unchanged (`Headers.getSetCookie()`), sets
`Cache-Control: no-store`, and never caches.

**API trusts only the proxy.** Requests to `/api/**` without the correct
`X-Proxy-Auth` header get 404, compared in constant time. Health endpoints stay
open for Render's checks. Forwarded headers are honoured only from proxied
requests, so a direct caller cannot spoof an IP for rate limiting. The direct
`onrender.com` URL still exists, but it never receives the session cookie,
because the cookie belongs to the Pages host.

**Sessions (Stage 4).**

- Spring Security JSON login creates a server-side session. Spring Session
  JDBC stores it in PostgreSQL (new tables, granted to `ward_app`), so it
  survives restarts and Render sleeps.
- Cookie `__Host-WARDSESSION`: `Secure; HttpOnly; SameSite=Lax; Path=/`, no
  `Domain`. The `__Host-` prefix pins it to the exact Pages host.
- Idle timeout 30 min, absolute lifetime 12 h, re-checked on each request.
- Logout invalidates the server session and clears the cookie.
- The session id changes at login (fixation protection).
- Deactivating a staff member deletes their sessions. Every use case already
  reloads the actor and refuses inactive accounts, so a deactivated user is
  locked out on their next request even before the sessions are removed.
- Identity comes only from the session. Use cases take `actorId` from the
  authenticated principal, never from the request body.

**CSRF.** Spring Security's SPA CSRF support. The token cookie `XSRF-TOKEN` is
readable by script (same origin) and must be echoed in `X-XSRF-TOKEN` on every
state-changing request. Masked tokens defend against BREACH. `SameSite=Lax` on
the session cookie is a second layer, not a replacement. CSRF stays enabled.

**Passwords and login abuse.**

- Passwords are hashed with the delegating encoder (bcrypt today, Argon2id once
  the memory cost is measured on 512 MB).
- Unknown-user logins compare against a dummy hash, to keep timing even.
- Rate limit per username and per client IP: 5 failures in 15 min triggers a
  growing delay, and 20 locks the account until an admin unlocks it. Counters
  live in PostgreSQL, so they survive restarts and work with more than one
  instance.
- The response never says whether the username exists.

**Security audit.** `LOGIN_SUCCEEDED`, `LOGIN_FAILED` (username hash, IP),
`LOGOUT`, `SESSION_EXPIRED`, `ACCOUNT_LOCKED` and `PASSWORD_CHANGED` go to
`audit_event`. Access denials are already audited.

**Authorization.** Role checks plus record-level care access (ADR 8) stay in
the use cases, so every entry point gets them. Controllers only translate HTTP.

## Consequences

- Each API call costs one Pages Function invocation. 100,000 a day is far above
  what a demonstration ward needs. If exceeded, `/api` fails until midnight UTC
  while the static app keeps loading. The UI must say so plainly.
- One extra network hop (Cloudflare edge to Render). It is small next to
  Render's wake time.
- When Render is asleep, the proxied request simply waits for it: there is no
  wall-clock limit while the browser is connected. The UI shows "starting".
- Preview deployments (`<hash>.<app>.pages.dev`) get their own host-only
  cookies, so they cannot read production sessions.
- Moving to a custom domain later changes only the proxy target and cookie
  host. The API and session design stay the same.
- To verify at deploy time (Stage 5): `Set-Cookie` passes through the Function
  unchanged; requests without the proxy secret are refused; login works in
  Safari, Firefox and Chrome with third-party cookies blocked.

## As implemented (Stage 4)

Built and tested as described above, with these differences:

- **Header names.** The proxy sends `X-Ward-Proxy-Auth` (the secret) and
  `X-Ward-Client-IP` (from `CF-Connecting-IP`) instead of `X-Proxy-Auth` and
  `X-Forwarded-For`. The API never reads any `X-Forwarded-*` header
  (`server.forward-headers-strategy: none`), so there is no header a client
  could spoof that the API would believe. The client address is read only
  when the secret matched.
- **CSRF cookie.** `__Host-XSRF-TOKEN` (`Secure`, `SameSite=Strict`, readable
  by script), sent back in `X-XSRF-TOKEN`. Plain `XSRF-TOKEN` only in the
  `local` profile, which runs over plain HTTP.
- **Login abuse.** No permanent lock. A lock that only an administrator can
  lift lets anyone who knows a username lock that person out. Instead there
  are fixed 15-minute windows: 5 failures per username and address, 20 per
  username from anywhere, 50 per address across usernames. Past a limit the
  answer is 429 `LOGIN_THROTTLED` with `Retry-After`, even for the right
  password. The attempt is counted before the password is checked, so
  parallel guesses cannot slip past the limit. The audit action is
  `LOGIN_THROTTLED`, not `ACCOUNT_LOCKED`.
- **Hashing.** bcrypt (cost 10) through the delegating encoder. Argon2id was
  not adopted: bcrypt's memory use is negligible on 512 MB and its cost is
  already measured.
- **Proxy checks added.** Writes are refused (403) when `Sec-Fetch-Site` is
  not `same-origin` or `Origin` is another site; only the API's own cookies
  are forwarded; a `Set-Cookie` with a `Domain` attribute is dropped; paths
  outside `/api/v1/` and methods other than GET, HEAD, POST, PUT and DELETE
  are refused without calling the API; bodies over 64 KiB get 413 at both the
  proxy and the API; upstream redirects become 502.
- **Verified locally first.** `scripts/proxy-e2e.sh` runs the
  real API behind the Function in `wrangler pages dev` (workerd, the runtime
  Cloudflare uses) and checks sign-in, the cookie attributes, sign-out, cache
  headers and that going around the proxy gets 404 even with a stolen
  session cookie. It passed in Chromium. Firefox and WebKit builds could not
  be downloaded in the build environment, so those two browsers
  and the real Pages deployment were left for later (below).
- **Stage 5.** The proxy test now serves the built app over HTTPS on a
  production-like hostname, so the `__Host-` cookies are the real ones, and
  passes in Chromium, Firefox and WebKit (run from Playwright's Docker image).
  It also covers an expired session, a forged CSRF token, a role refusal and
  a cross-site write ([security](../security.md)). Not checked: Safari
  itself, and third-party cookie blocking settings.
- **Live, 11 December 2026.** The same proxy checks passed on the deployed site
  in Chromium, Firefox and WebKit.

Quota facts re-checked on 2026-12-08 in Cloudflare's documentation: Functions
requests are billed as Workers requests (100,000 a day on the free plan, reset
at midnight UTC, error 1027 past the limit); static asset requests are free
and unlimited when no Function runs for them; 10 ms CPU per request; 50
subrequests per invocation; 128 MB memory per isolate; `_routes.json` allows
up to 100 rules and `exclude` beats `include`.
