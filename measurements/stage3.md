# Stage 3 measurements: the API on PostgreSQL

Taken on 2026-12-07 after the JDBC adapters, the V3 migration and the
production pool settings were in place. Same machine and method as Stage 1,
so the numbers compare with `startup-memory-jvm.csv`. They describe this
machine, not a Render instance, whose CPU share is not published.

## Startup and memory (`stage3-startup-memory-jvm.csv`)

JVM image with the AOT cache, 512 MB limit, empty schema (Flyway applies
V1-V3), then 60 s of 20 concurrent clients on `/actuator/health`:

| CPU | Seconds to healthy | Memory after start | Memory after load | Errors |
| --- | --- | --- | --- | --- |
| 1.0 | 12.5, 5.6 | 160, 168 MiB | 203, 202 MiB | 0 |
| 0.5 | 13.7, 13.5 | 174, 157 MiB | 210, 214 MiB | 0 |

Compared with Stage 1 (5.7-6.1 s at 1.0 CPU, 11-12 s at 0.5), the second run
at 1.0 CPU is unchanged. The first one includes a cold image and page cache on
this machine. At 0.5 CPU startup is about 2 s slower, which is the extra
beans, adapters and migration. Memory stays at about 40% of 512 MB.

## Use cases under concurrent load (`./gradlew :backend:measureServiceLoad`)

The real services on PostgreSQL 18 in a container, connected as the
restricted `ward_app` role with the production session settings. 256 MB heap,
virtual threads, 30 s per run. Each client loops over a mix: name search,
admit (any free bed), open a patient record, discharge (cancelling pending
procedures). The test JVM is not CPU-limited, so throughput is an upper
bound. What matters here is pool behaviour.

| Clients | Pool | Requests/s | p50 | p95 | p99 | Max | Pool in use (max) | Waiting for a connection (max) | Heap used |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 10 | 5 | 1,041 | 3.4 ms | 13 ms | 28 ms | 406 ms | 5 | 9 | 32 MiB |
| 50 | 5 | 1,218 | 4.5 ms | 204 ms | 413 ms | 1.8 s | 5 | 49 | 53 MiB |
| 200 | 5 | 1,103 | 5.2 ms | 1.0 s | 2.0 s | 5.2 s | 5 | 199 | 54 MiB |
| 50 | 10 | 1,335 | 6.0 ms | 186 ms | 404 ms | 2.4 s | 10 | 49 | 43 MiB |

No request failed with `BUSY` (deadlock or lock timeout) or
`STORAGE_UNAVAILABLE` in any run. The other outcomes (`NO_FREE_BED`,
`PATIENT_ALREADY_ADMITTED`, `ACCESS_DENIED` for records the doctor may not
open, `STALE_VERSION`) are the workload colliding with itself, as intended.

What this shows:

- A pool of 5 saturates at about 1,100 use cases a second. More clients add
  queueing (p95 grows), not errors. No request waited anywhere near the 10 s
  connection timeout.
- Doubling the pool to 10 gains about 10% throughput, because the work is
  short transactions on a database that is the bottleneck. Five stays the
  default. It keeps well inside Neon's free connection limits and leaves
  headroom on a small instance.
- Heap use is small. Memory pressure on 512 MB comes from the JVM itself
  (metaspace, code cache, threads), not from request handling.

## Database outage and idle release (`stage3-db-outage.txt`)

`scripts/check-db-outage.sh ward-admissions:stage3 0.5`:

| Moment | `/health` | `/health/readiness` | `/health/liveness` |
| --- | --- | --- | --- |
| Before | 200 | 200 | 200 |
| 3 s and 28 s after PostgreSQL stopped | 503 after 10 s | 503 after 10 s | 200 at once |
| 5 s after it returned | 200 | 200 | 200 |
| After 150 s idle, first request | 200 | 200 (16 ms) | 200 |

- Liveness does not depend on the database, so a platform restart policy will
  not kill a healthy process during a database outage.
- The pool recovers by itself within 5 s of the database returning.
- With `minimum-idle: 0` and `idle-timeout: 120 s`, the API held **0**
  connections after 150 s idle. That is what lets a Neon compute scale to zero
  while the API is awake but unused. The next request opened a new connection
  and was served in 16 ms locally. Against a suspended Neon compute it would
  also wait for the resume, which Neon puts at a few hundred milliseconds,
  well inside the 10 s connection timeout. That last part is Neon's figure
  and has not been measured here, because no Neon project exists yet.
