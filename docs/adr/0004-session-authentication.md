# 4. Server-side sessions with cookie CSRF protection

Status: accepted, 2026-12-07; topology and details in ADR 10

## Context

The browser app and the API are one product. Staff accounts are internal, with
no third-party sign-in. Tokens kept in browser storage are readable by any
injected script.

## Decision

Spring Security form-style JSON login creates a server-side session stored in
an `HttpOnly` cookie. CSRF protection uses `CookieCsrfTokenRepository`: the SPA
reads `XSRF-TOKEN` and sends it back in `X-XSRF-TOKEN` on state-changing
requests. Sessions are stored in PostgreSQL (Spring Session JDBC) from Stage 4,
so a restart of the free instance doesn't sign everyone out.

## Consequences

- Logout and session expiry are enforced by the server.
- In production the UI and API must share a site, so that `SameSite=Lax`
  cookies are sent. On Pages + Render this means proxying `/api` through the
  Pages domain or serving both under one custom domain. To be confirmed during
  the hosting spike (see ADR 5).
