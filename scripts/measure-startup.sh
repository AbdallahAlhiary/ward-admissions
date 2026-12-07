#!/usr/bin/env bash
# Measures cold start and memory of the API container under a CPU and memory
# limit, against a PostgreSQL container on the same Docker network.
#
#   scripts/measure-startup.sh <image> <cpus> <memory> <runs> [aot|noaot]
#
# Prints one CSV line per run:
#   cpus,memory,mode,run,seconds_to_healthy,mem_after_start_mib,mem_after_load_mib,load_errors
set -euo pipefail

image=$1 cpus=$2 memory=$3 runs=$4 mode=${5:-aot}
net=ward-measure
docker network inspect $net >/dev/null 2>&1 || docker network create $net >/dev/null

if ! docker ps --format '{{.Names}}' | grep -q '^ward-measure-db$'; then
  docker run -d --rm --name ward-measure-db --network $net \
    -e POSTGRES_DB=ward_admissions -e POSTGRES_USER=ward -e POSTGRES_PASSWORD=ward \
    postgres:18-alpine >/dev/null
  until docker exec ward-measure-db pg_isready -U ward -d ward_admissions >/dev/null 2>&1; do sleep 1; done
fi

entry=()
if [[ $mode == noaot ]]; then entry=(--entrypoint java); fi

mib() { docker stats --no-stream --format '{{.MemUsage}}' "$1" | awk '{v=$1; if (v ~ /GiB/) {sub("GiB","",v); v*=1024} else {sub("MiB","",v)}; printf "%.0f", v}'; }

for run in $(seq 1 "$runs"); do
  docker exec ward-measure-db psql -q -U ward -d ward_admissions -c 'drop schema public cascade; create schema public;' >/dev/null
  start=$(date +%s.%N)
  if [[ $mode == noaot ]]; then
    docker run -d --rm --name ward-measure-api --network $net --cpus "$cpus" --memory "$memory" \
      -e DATABASE_URL=jdbc:postgresql://ward-measure-db:5432/ward_admissions -p 18080:8080 \
      "${entry[@]}" "$image" -jar ward-admissions.jar >/dev/null
  else
    docker run -d --rm --name ward-measure-api --network $net --cpus "$cpus" --memory "$memory" \
      -e DATABASE_URL=jdbc:postgresql://ward-measure-db:5432/ward_admissions -p 18080:8080 \
      "$image" >/dev/null
  fi
  until curl -fs localhost:18080/actuator/health 2>/dev/null | grep -q '"UP"'; do
    sleep 0.25
    if ! docker ps --format '{{.Names}}' | grep -q '^ward-measure-api$'; then echo "container exited" >&2; exit 1; fi
  done
  end=$(date +%s.%N)
  sleep 3
  mem_start=$(mib ward-measure-api)
  # 60 s of 20 concurrent clients on the health endpoint, which checks the database.
  errors=$(seq 1 20 | xargs -P 20 -I{} bash -c '
    e=0; t=$((SECONDS+60))
    while (( SECONDS < t )); do
      code=$(curl -s -o /dev/null -w "%{http_code}" --max-time 10 localhost:18080/actuator/health) || code=000
      [[ $code == 200 ]] || e=$((e+1))
    done; echo $e' | awk '{s+=$1} END {print s+0}')
  mem_load=$(mib ward-measure-api)
  printf '%s,%s,%s,%s,%.1f,%s,%s,%s\n' "$cpus" "$memory" "$mode" "$run" "$(echo "$end - $start" | bc)" "$mem_start" "$mem_load" "$errors"
  docker logs ward-measure-api > "measurements/raw/api-${cpus}-${mode}-${run}.log" 2>&1 || true
  docker stop ward-measure-api >/dev/null
  sleep 2
done
