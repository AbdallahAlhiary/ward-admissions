# 12. A small React app on a generated client

Status: accepted (Stage 5; live since 11 December 2026)

## Context

The API was finished first, with its contract in `docs/api/openapi.json`.
The app has to cover three roles and every workflow, run as static files on
Cloudflare Pages, survive a server that sleeps on the free plan, and stay
small enough for one person to maintain.

## Decision

- React, React Router and TanStack Query, and nothing else at run time. No
  component library or CSS framework: the screens need tables, forms, cards
  and dialogs, which plain components and one stylesheet cover, and the look
  is then this project's own.
- A client generated from the OpenAPI file by a short script in the repo,
  checked in CI (`npm run api:check`). A generator package would add a
  dependency and a runtime for the same result.
- TanStack Query as the only cache of server data. Reads retry only when the
  server could not answer; writes never retry on their own, and send an
  idempotency key so a manual retry is safe.
- The server decides everything. The client hides what a role cannot do,
  but holds no rule the API does not also enforce, and shows the API's
  refusals as they are.
- A readiness gate before the first screen instead of keep-alive requests:
  the app waits for a sleeping server and says so, with the real elapsed
  time.

## Consequences

- One bundle of about 150 kB gzipped; route splitting is left for later.
- Every new endpoint needs the OpenAPI file regenerated, then the client.
- Components are hand-built, so accessibility is tested (axe, keyboard,
  focus) rather than inherited from a library.

Details: [`docs/frontend.md`](../frontend.md).
