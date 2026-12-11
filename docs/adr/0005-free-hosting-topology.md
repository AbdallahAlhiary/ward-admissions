# 5. Free hosting: Cloudflare Pages, Render and Neon

Status: accepted, and live since 11 December 2026 with the JVM + AOT image.
Free-tier terms rechecked 2026-12-10. On the live site the API started in 55
seconds, and a visitor to a sleeping demo waited 76. Step-by-step setup is in [`docs/deployment.md`](../deployment.md).

## Context

Hosting must cost nothing, need no payment card and stay available long term.
The API is a Spring Boot application and the data needs PostgreSQL.

Free-tier facts this decision relies on (checked 2026-12-07):

- Render free web service: 512 MB memory. It sleeps after 15 minutes without
  traffic and can take about a minute to wake. Each workspace gets 750 free
  instance hours a month, **shared by every free web service in the
  workspace**. Only running hours count. If the hours run out, all free web
  services in the workspace are suspended until the next month. Without a
  payment method, going over the build-minute allowance disables new builds
  rather than charging. CPU share is not published.
- Render free PostgreSQL expires after 30 days, so it is not used.
- Neon free plan: no card, 1 GB storage per project, 100 compute-unit hours a
  month (400 h at 0.25 CU), scales to zero after 5 minutes idle and resumes in "a few hundred
  milliseconds" according to Neon.

## Measurements

From `measurements/` (Docker, 512 MB, three runs each; time until
`/actuator/health` is `UP`, including Flyway):

| CPU | JVM, no AOT cache | JVM + JDK AOT cache | GraalVM native |
| --- | --- | --- | --- |
| 0.1 | 105–113 s | 62–68 s | 3.7–3.8 s |
| 0.5 | 17–19 s | 11–12 s | 0.8 s |
| 1.0 | 9.0–9.3 s | 5.7–6.1 s | 0.8–0.9 s |
| Memory after start / after load | 161–175 / 182–221 MB | 145–164 / 191–200 MB | 75–76 / 29–107 MB |

No request failed during 60 s of 20 concurrent clients in any configuration.
With PostgreSQL stopped, health returns 503 after the 10 s pool timeout, and
the API recovers by itself within 5 s of the database returning
(`measurements/db-outage.md`).

## Decision

- UI: Cloudflare Pages (static, does not sleep).
- API: Render free web service.
- Database: Neon free plan.
- The UI shows a "server starting" state while the API wakes.

Memory is not the constraint: both images stay below 45% of 512 MB under load.
Cold start is. On top of Render's own wake time, the JVM image adds about 6 s
if a free instance gets a full CPU and about a minute if it gets a tenth of
one. The native image adds under 4 s even at a tenth of a CPU.

The JVM image with the AOT cache is the default, because it is built by
Render from the repository and needs nothing else. The native image is kept as
a tested build target. The live start time is close to the JVM image's at a
tenth of a CPU. The JVM image stays: it is simpler to deploy, and the app
explains the wait.

## Consequences

- Native has costs. The build needs about 5.3 GB of memory and 4 minutes, so
  it has to run in CI and be pushed to a container registry for Render to pull.
  Render documents image deploys for web services but does not say whether free
  instances can run them. That still needs checking. Native also needs the
  backend test suite run against the native binary (`nativeTest`) before it
  can be trusted with new features, because reflection and resources behave
  differently there.
- One free Render service awake all month would use about 744 of the 750
  workspace hours. Sleep keeps real use far lower, but other free services in
  the same workspace draw from the same 750 hours.
- Render's health check uses the liveness probe, which does not touch the
  database, so health checks alone never keep Neon awake. While the API is
  awake its hourly housekeeping (expired sessions, old idempotency records)
  does wake Neon briefly; once Render puts the API to sleep nothing runs, and
  Neon scales to zero after 5 minutes.
- The free Pages Function quota (100,000 requests a day, shared with any
  Workers on the account) is far above what a portfolio demo needs. Static
  files do not count against it.
- If Render or Neon change their free tiers, the same images and migrations
  run on any container host and any PostgreSQL.
