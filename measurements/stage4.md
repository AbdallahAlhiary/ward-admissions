# Stage 4 measurements: the API with sign-in, sessions and the demo

Taken on 2026-12-08 with the same machine, script and limits as Stages 1 and
3 (`scripts/measure-startup.sh`), so the numbers compare with
`stage3-startup-memory-jvm.csv`. They describe this machine, not a Render
instance, whose CPU share is not published.

## Startup and memory (`stage4-startup-memory-jvm.csv`)

JVM image with the AOT cache (`ward-admissions:stage4`), 512 MB limit, empty
schema (Flyway applies V1-V4), proxy secret set, then 60 s of 20 concurrent
clients on `/actuator/health`:

| Profile | CPU | Seconds to healthy | Memory after start | Memory after load | Errors |
| --- | --- | --- | --- | --- | --- |
| default | 1.0 | 7.2, 7.8 | 152, 161 MiB | 215, 212 MiB | 0 |
| default | 0.5 | 19.5, 15.0 | 182, 157 MiB | 220, 215 MiB | 0 |
| demo | 1.0 | 10.6 | 195 MiB | 216 MiB | 0 |
| demo | 0.5 | 20.1 | 200 MiB | 227 MiB | 0 |

- Against Stage 3 (5.6-12.5 s at 1.0 CPU, about 13.5 s at 0.5), Spring
  Security, Spring Session and the new beans add roughly 1.5-2 s at 1.0 CPU
  and 2-6 s at 0.5. The first 0.5 run includes a cold page cache.
- The demo profile's first start also seeds two weeks of history through the
  use cases, in one transaction: about 3 s more
  at 1.0 CPU and 5 s at 0.5. Later starts on a seeded database skip it.
- Memory after load stays at 212-227 MiB, under half the 512 MB limit, as in
  Stage 3. Sessions add one small row per signed-in user, in the database,
  not on the heap.

## Tests

| Suite | Count | Time on this machine |
| --- | --- | --- |
| Backend (JUnit, PostgreSQL 18 in Testcontainers) | 389 | about 2 min |
| Original coursework (unchanged) | 9 | seconds |
| Frontend unit (6) and proxy (16) tests (Vitest) | 22 | under 1 s |
| Shell in a browser (Playwright) | 1 | seconds |
| Proxy in a browser through `wrangler pages dev` (Chromium) | 5 | about 2 s after start-up |

## Not measured

- Throughput through the proxy. `wrangler pages dev` is a local simulator; the
  real figure needs the deployed Function and Render (Stage 5).
- Firefox and WebKit: their Playwright builds could not be downloaded here.
