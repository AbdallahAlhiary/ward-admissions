# Measurements

Startup time and memory of the API under the limits of a free hosting plan,
emulated locally with Docker (`--cpus`, `--memory 512m`). Render does not
publish the CPU share of its free instances, so each image is measured at
0.1, 0.5 and 1.0 CPU. These numbers come from one development machine. They
show how the options compare, but they do not predict exactly what a hosted
instance will do.

| File | Image | Produced by |
| --- | --- | --- |
| `startup-memory-jvm.csv` | `backend/Dockerfile` (JVM, with and without the JDK AOT cache) | `scripts/measure-startup.sh <image> <cpus> 512m 3 aot\|noaot` |
| `startup-memory-native.csv` | `backend/Dockerfile.native` (GraalVM native image) | `scripts/measure-startup.sh <image> <cpus> 512m 3 native` |

Columns:

- `seconds_to_healthy`: time from `docker run` until `/actuator/health`
  reports `UP`. This includes connecting to PostgreSQL and running Flyway on an
  empty schema.
- `mem_after_start_mib` / `mem_after_load_mib`: container memory from
  `docker stats`, read 3 s after startup and again after the load.
- `load_errors`: responses other than 200 during 60 s of 20 concurrent
  clients calling the health endpoint. Each call checks the database.

## Load harness corrections

The first load runs sent requests through the host's published port. At
1.0 CPU they reported hundreds of errors. The cause was the host running out
of ephemeral ports (about 28k in the default range), not the API. Those rows
were measured again with the client in a container on the same Docker
network. The native image is fast enough (about 500 requests/s) to exhaust
the client container's own port range in 60 s as well, which shows up as curl
exit code 7 ("couldn't connect"). The client now uses a wider port range and
`tcp_tw_reuse`. All rows in these files come from the corrected harness.

The JVM runs without the AOT cache at 0.1 CPU (runs 2 and 3) overlapped a
native-image build on the same machine, so they are probably slower than they
should be.

`raw/` (ignored by git) keeps the API logs of each run.

## Stage 3

[`stage3.md`](stage3.md): startup and memory with the PostgreSQL adapters in
place (`stage3-startup-memory-jvm.csv`), use-case throughput and pool
behaviour under concurrent load, and the outage, readiness and idle-release
check.
