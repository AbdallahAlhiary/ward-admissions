#!/usr/bin/env bash
# Starts the API under the given CPU limit, stops PostgreSQL for 30 s, and records
# what the health, readiness and liveness endpoints return before, during and after
# the outage. Then leaves the API idle and checks that the pool lets go of every
# connection (so a serverless database can suspend), and that the first request
# after that is served.
#   scripts/check-db-outage.sh <image> <cpus>
set -euo pipefail
image=$1 cpus=$2 net=ward-measure
docker network inspect $net >/dev/null 2>&1 || docker network create $net >/dev/null
docker rm -f ward-outage-db ward-outage-api >/dev/null 2>&1 || true
docker run -d --name ward-outage-db --network $net -e POSTGRES_DB=ward_admissions \
  -e POSTGRES_USER=ward -e POSTGRES_PASSWORD=ward postgres:18-alpine >/dev/null
until docker exec ward-outage-db pg_isready -U ward -d ward_admissions >/dev/null 2>&1; do sleep 1; done
docker run -d --name ward-outage-api --network $net --cpus "$cpus" --memory 512m \
  -e DATABASE_URL=jdbc:postgresql://ward-outage-db:5432/ward_admissions -e DATABASE_USERNAME=ward -e DATABASE_PASSWORD=ward -p 18081:8080 "$image" >/dev/null
until curl -fs localhost:18081/actuator/health >/dev/null 2>&1; do sleep 1; done
one() { curl -s -o /dev/null -w '%{http_code} in %{time_total}s' --max-time 20 "localhost:18081/actuator/health${1:-}"; }
probe() { printf '%-28s health %s | readiness %s | liveness %s\n' "$1" "$(one)" "$(one /readiness)" "$(one /liveness)"; }
app_connections() { docker exec ward-outage-db psql -tA -U ward -d ward_admissions -c \
  "select count(*) from pg_stat_activity where application_name = 'ward-admissions'"; }
probe "before outage:"
docker stop ward-outage-db >/dev/null
sleep 3; probe "database stopped:"
sleep 25; probe "after 28 s down:"
docker start ward-outage-db >/dev/null
until docker exec ward-outage-db pg_isready -U ward -d ward_admissions >/dev/null 2>&1; do sleep 1; done
for i in 1 2 3 4 5 6; do sleep 5; probe "database back +$((i*5)) s:"; done
printf 'api still running: %s\n' "$(docker inspect -f '{{.State.Running}}' ward-outage-api)"
printf 'app connections while busy: %s\n' "$(app_connections)"
sleep 150   # idle-timeout is 120 s and minimum-idle 0
printf 'app connections after 150 s idle: %s\n' "$(app_connections)"
probe "first request after idle:"
docker rm -f ward-outage-api ward-outage-db >/dev/null
