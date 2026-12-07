#!/usr/bin/env bash
# Starts the API under the given CPU limit, stops PostgreSQL for 30 s, and records
# what /actuator/health returns before, during and after the outage.
#   scripts/check-db-outage.sh <image> <cpus>
set -euo pipefail
image=$1 cpus=$2 net=ward-measure
docker network inspect $net >/dev/null 2>&1 || docker network create $net >/dev/null
docker rm -f ward-outage-db ward-outage-api >/dev/null 2>&1 || true
docker run -d --name ward-outage-db --network $net -e POSTGRES_DB=ward_admissions \
  -e POSTGRES_USER=ward -e POSTGRES_PASSWORD=ward postgres:18-alpine >/dev/null
until docker exec ward-outage-db pg_isready -U ward -d ward_admissions >/dev/null 2>&1; do sleep 1; done
docker run -d --name ward-outage-api --network $net --cpus "$cpus" --memory 512m \
  -e DATABASE_URL=jdbc:postgresql://ward-outage-db:5432/ward_admissions -p 18081:8080 "$image" >/dev/null
until curl -fs localhost:18081/actuator/health >/dev/null 2>&1; do sleep 1; done
probe() { printf '%s %s\n' "$1" "$(curl -s -o /dev/null -w '%{http_code} in %{time_total}s' --max-time 20 localhost:18081/actuator/health)"; }
probe "before outage:"
docker stop ward-outage-db >/dev/null
sleep 3; probe "database stopped:"
sleep 25; probe "after 28 s down:"
docker start ward-outage-db >/dev/null
until docker exec ward-outage-db pg_isready -U ward -d ward_admissions >/dev/null 2>&1; do sleep 1; done
for i in 1 2 3 4 5 6; do sleep 5; probe "database back +$((i*5)) s:"; done
printf 'api still running: %s\n' "$(docker inspect -f '{{.State.Running}}' ward-outage-api)"
docker rm -f ward-outage-api ward-outage-db >/dev/null
