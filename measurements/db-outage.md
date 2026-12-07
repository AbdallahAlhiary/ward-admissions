# Database outage

`scripts/check-db-outage.sh <image> 0.5` starts the API, stops PostgreSQL for
about 28 s, starts it again and probes `/actuator/health` throughout. Run on
both images on 2026-12-07:

| Moment | JVM (AOT cache) | Native image |
| --- | --- | --- |
| Before the outage | 200 in 0.009 s | 200 in 0.002 s |
| 3 s after the database stopped | 503 in 10.0 s | 503 in 10.0 s |
| 28 s after the database stopped | 503 in 10.0 s | 503 in 10.0 s |
| 5 s after the database returned | 200 in 0.032 s | 200 in 0.002 s |
| 10–30 s after it returned | 200 every probe | 200 every probe |
| Process still running at the end | yes | yes |

The API reports itself unhealthy rather than crashing. A request waits for the
Hikari connection timeout (10 s) and gets 503. When the database comes back,
the pool reconnects on its own within 5 s. The 10 s timeout leaves room for a
Neon compute to resume from scale-to-zero, which Neon puts at a few hundred
milliseconds.
