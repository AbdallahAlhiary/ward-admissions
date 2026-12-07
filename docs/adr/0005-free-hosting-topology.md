# 5. Free hosting: Cloudflare Pages, Render and Neon

Status: proposed, pending the Stage 1 measurements and a controlled deploy test

## Context

Hosting must cost nothing, need no payment card and stay available long term.
The API needs a JVM and the data needs PostgreSQL.

## Decision

- UI: Cloudflare Pages (static, no sleep).
- API: Render free web service built from `backend/Dockerfile`. It sleeps after
  15 minutes idle and takes about a minute to wake. The 750 free instance
  hours a month are shared by every free service in a Render workspace.
- Database: Neon free plan (no card, scales to zero after 5 minutes idle).
- The UI shows a "server starting" state while the API wakes.

## Consequences

- The first visit after a quiet period waits for a cold start, so start-up time
  is a product requirement. The image uses a JDK 25 AOT cache from a training
  run, a serial GC and a capped heap. Startup is measured under emulated
  limits in `measurements/`.
- If Render or Neon change their free tiers, the same Docker image and
  migrations run on any container host and any PostgreSQL.
