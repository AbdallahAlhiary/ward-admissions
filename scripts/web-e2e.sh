#!/usr/bin/env bash
# Runs the browser journeys of the web app against the real API and a throwaway PostgreSQL:
#   PostgreSQL (Docker, 127.0.0.1:55434) -> API jar (local + demo profiles) on 127.0.0.1:8082
#   -> `vite preview` of the production build on localhost:4173, which forwards /api to the API
#   -> Playwright (Chromium by default; E2E_BROWSERS="chromium firefox webkit" for the others, one after another).
# The database starts empty each run and is seeded with the fictional demo data. Nothing is deployed.
set -euo pipefail
cd "$(dirname "$0")/.."

for port in 8082 4173 55434; do
  if (echo > /dev/tcp/127.0.0.1/$port) 2>/dev/null; then echo "port $port is already in use" >&2; exit 1; fi
done
export DEMO_PASSWORD="local e2e only"
export E2E_DB_CONTAINER=ward-web-e2e-db
pids=()
cleanup() {
  for pid in "${pids[@]}"; do kill -- "-$pid" 2>/dev/null || true; done
  docker rm -f $E2E_DB_CONTAINER >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker run -d --rm --name $E2E_DB_CONTAINER -p 127.0.0.1:55434:5432 \
  -e POSTGRES_DB=ward_admissions -e POSTGRES_USER=ward -e POSTGRES_PASSWORD=ward postgres:18-alpine >/dev/null
until docker exec $E2E_DB_CONTAINER pg_isready -U ward -d ward_admissions >/dev/null 2>&1; do sleep 1; done

./gradlew -q :backend:bootJar
jar=$(ls backend/build/libs/*.jar | grep -v plain | head -1)
java=${JAVA_HOME:+$JAVA_HOME/bin/}java
mkdir -p build
# Every test browser writes from 127.0.0.1, so the per-address demo write limit (30 a minute) is raised for this run.
SPRING_PROFILES_ACTIVE=local,demo SERVER_PORT=8082 SERVER_ADDRESS=127.0.0.1 \
  SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:55434/ward_admissions \
  DEMO_RESET_CRON=- \
  WARD_ADMISSIONS_DEMO_WRITES_PER_MINUTE=1000 WARD_ADMISSIONS_DEMO_MINIMUM_RESET_INTERVAL=1s \
  setsid "$java" -jar "$jar" > build/web-e2e-api.log 2>&1 &
pids+=($!)
for _ in $(seq 1 120); do curl -fs http://127.0.0.1:8082/actuator/health/readiness >/dev/null 2>&1 && break; sleep 1; done
curl -fs http://127.0.0.1:8082/actuator/health/readiness >/dev/null || { echo "The API did not start; see build/web-e2e-api.log" >&2; exit 1; }

cd frontend
VITE_DEMO_PASSWORD="$DEMO_PASSWORD" npm run -s build
API_ORIGIN=http://127.0.0.1:8082 setsid npx vite preview --port 4173 --strictPort --host localhost \
  > ../build/web-e2e-preview.log 2>&1 &
pids+=($!)
for _ in $(seq 1 30); do curl -fs http://localhost:4173/ >/dev/null 2>&1 && break; sleep 1; done

# Each browser gets the demo data in its starting state: the journeys admit patients and fill beds.
reset_demo() {
  local jar=/tmp/web-e2e-cookies.$$ token
  rm -f $jar
  curl -fs -c $jar -b $jar http://localhost:4173/api/v1/auth/csrf -o /dev/null
  token=$(awk '$6 == "XSRF-TOKEN" {print $7}' $jar)
  curl -fs -c $jar -b $jar -H "X-XSRF-TOKEN: $token" -H 'Content-Type: application/json' \
    -d "{\"username\":\"demo.admin\",\"password\":\"$DEMO_PASSWORD\"}" http://localhost:4173/api/v1/auth/login -o /dev/null
  token=$(awk '$6 == "XSRF-TOKEN" {print $7}' $jar)
  curl -fs -c $jar -b $jar -X POST -H "X-XSRF-TOKEN: $token" http://localhost:4173/api/v1/demo/reset -o /dev/null
  rm -f $jar
}
# PLAYWRIGHT_IMAGE runs the browsers from Playwright's own Docker image (for machines that cannot download the
# Firefox and WebKit builds), on the host network so that localhost is the same.
playwright() {
  if [ -n "${PLAYWRIGHT_IMAGE:-}" ]; then
    docker run --rm --network host --ipc host -e E2E_BROWSERS -e DEMO_PASSWORD -e E2E_DB_CONTAINER -e CI \
      -v "$PWD/..:/repo" -w /repo/frontend \
      -v /var/run/docker.sock:/var/run/docker.sock -v "$(command -v docker):/usr/bin/docker:ro" \
      "$PLAYWRIGHT_IMAGE" npx playwright test "$@"
  else
    npx playwright test "$@"
  fi
}
status=0
for browser in ${E2E_BROWSERS:-chromium}; do
  reset_demo
  E2E_BROWSERS=$browser playwright --project="$browser" "$@" || status=$?
done
# Every failed or throttled sign-in of the run, for diagnosing a test that could not sign in.
docker exec $E2E_DB_CONTAINER psql -U ward -d ward_admissions -Atc \
  "select occurred_at, action, details from audit_event where action in ('LOGIN_FAILED', 'LOGIN_THROTTLED') order by occurred_at" \
  > ../build/web-e2e-failed-logins.txt 2>&1 || true
exit $status
