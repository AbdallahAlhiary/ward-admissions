#!/usr/bin/env bash
# Runs the browser tests of the Pages Function proxy against the real API:
#   PostgreSQL (Docker) -> API jar (demo profile, proxy secret required, Secure cookies) on 127.0.0.1:8081
#   -> `wrangler pages dev` (workerd, the Cloudflare runtime) serving frontend/dist and functions/ on localhost:8788
#   -> Playwright, in each browser listed in PROXY_E2E_BROWSERS (default chromium,firefox,webkit).
# Everything listens on loopback only and is stopped on exit. Nothing is deployed.
set -euo pipefail
cd "$(dirname "$0")/.."

for port in 8081 8788 55432; do
  if (echo > /dev/tcp/127.0.0.1/$port) 2>/dev/null; then echo "port $port is already in use" >&2; exit 1; fi
done
secret=$(head -c 32 /dev/urandom | base64 | tr -d '/+=')
export DEMO_PASSWORD="local proxy test only"
db=ward-proxy-e2e-db
pids=()
cleanup() {
  for pid in "${pids[@]}"; do kill -- "-$pid" 2>/dev/null || true; done  # each runs in its own process group
  docker rm -f $db >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker run -d --rm --name $db -p 127.0.0.1:55432:5432 \
  -e POSTGRES_DB=ward_admissions -e POSTGRES_USER=ward -e POSTGRES_PASSWORD=ward postgres:18-alpine >/dev/null
until docker exec $db pg_isready -U ward -d ward_admissions >/dev/null 2>&1; do sleep 1; done

./gradlew -q :backend:bootJar
jar=$(ls backend/build/libs/*.jar | grep -v plain | head -1)
java=${JAVA_HOME:+$JAVA_HOME/bin/}java
SPRING_PROFILES_ACTIVE=demo SERVER_PORT=8081 SERVER_ADDRESS=127.0.0.1 \
  DATABASE_URL=jdbc:postgresql://127.0.0.1:55432/ward_admissions DATABASE_USERNAME=ward DATABASE_PASSWORD=ward \
  PROXY_SHARED_SECRET="$secret" DEMO_RESET_CRON=- \
  setsid "$java" -jar "$jar" > build/proxy-e2e-api.log 2>&1 &
pids+=($!)
wait_for() { # url, what
  for _ in $(seq 1 120); do curl -fs "$1" >/dev/null 2>&1 && return 0; sleep 1; done
  echo "$2 did not start; see build/proxy-e2e-*.log" >&2; exit 1
}
wait_for http://127.0.0.1:8081/actuator/health/readiness "The API"

cd frontend
npm run -s build
WRANGLER_SEND_METRICS=false setsid npx wrangler pages dev dist --port 8788 --ip localhost \
  --binding API_ORIGIN=http://127.0.0.1:8081 --binding PROXY_SHARED_SECRET="$secret" \
  > ../build/proxy-e2e-pages.log 2>&1 &
pids+=($!)
wait_for http://localhost:8788/ "wrangler pages dev"

API_DIRECT=http://127.0.0.1:8081 npx playwright test --config playwright.proxy.config.ts
