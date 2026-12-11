# Deploying the demo for free

The public demo runs on three free plans: the web app and its `/api` proxy on
Cloudflare Pages, the API on a Render free web service, and PostgreSQL on a Neon
free project. None of them needs a payment card, and none of them charges when
a limit is reached: each one stops or slows the service instead (see the
table below). The demo has been live at
[ward-admissions.pages.dev](https://ward-admissions.pages.dev) since
11 December 2026.

```mermaid
flowchart LR
  B[Browser] -- "HTTPS, same origin" --> P["Cloudflare Pages<br/>static app + /api Function"]
  P -- "HTTPS + shared secret" --> R["Render free web service<br/>Spring Boot API (Docker)"]
  R -- "TLS, ward_app login" --> N[("Neon free<br/>PostgreSQL 18")]
```

## Free-plan limits that matter

Checked in the providers' own documentation on 10 December 2026.

| Provider | Limit | What happens at the limit | Effect on this project |
| --- | --- | --- | --- |
| [Render free web service](https://render.com/docs/free) | 0.1 CPU, 512 MB ([compute plans](https://render.com/docs/compute-plans)); 750 instance hours a month per workspace, shared by all free services in it; sleeps after 15 minutes without inbound traffic, about a minute to wake | Hours used up: every free service in the workspace is suspended until the next month. Bandwidth used up without a payment method: suspended. Build minutes used up without a payment method: new builds disabled, running services continue | One service awake all month is about 744 hours; other free services in the same workspace share the 750. Measured start of the JVM image with its AOT cache at 0.1 CPU: 62 to 68 s, on top of Render's own wake time |
| [Neon free](https://neon.com/docs/introduction/plans) | 100 CU-hours per project a month (400 hours at 0.25 CU); 1 GB storage per project; 5 GB egress; suspends after 5 minutes idle, which cannot be turned off; no card ([pricing](https://neon.com/pricing)) | Compute or egress used up: the project's compute is suspended until next month. Storage full: writes fail, reads work. No overage charges | The API keeps no idle connections (pool minimum 0) and Render's health check uses liveness, which does not touch the database. The demo data is well under 10 MB |
| [Cloudflare Pages Functions](https://developers.cloudflare.com/pages/functions/pricing/) | Function calls count against the Workers free quota: 100,000 a day, reset at midnight UTC; 10 ms CPU per call ([limits](https://developers.cloudflare.com/workers/platform/limits/)) | Static files keep loading (they are free and unlimited); `/api` calls fail until the reset | A screen makes a few calls, and an open live view one a minute. No keep-alive traffic is sent |

## Order of steps

Each step only needs the result of the ones before it.

### 1. Neon

1. Create a project in a European region (Frankfurt is closest to Render's
   `frankfurt` region). Set the compute to a fixed 0.25 CU.
2. In the SQL editor, create the restricted role the API will log in as. The
   first migration grants `ward_app` exactly what the application needs (V3)
   and leaves an existing role in place:

   ```sql
   create role ward_app nologin;
   create role ward_api login password '<a long random password>' in role ward_app;
   ```

3. Note the **direct** connection host (not the `-pooler` one). The JDBC URL is
   `jdbc:postgresql://<host>/<database>?sslmode=require`.

### 2. Render

1. New → Blueprint → this repository. `render.yaml` describes one free Docker
   web service, `ward-admissions-api`, in Frankfurt, with automatic deploys off.
2. Fill in the variables it asks for: `DATABASE_URL`, `DATABASE_USERNAME` and
   `DATABASE_PASSWORD` (the `ward_api` login), `SPRING_FLYWAY_USER` and
   `SPRING_FLYWAY_PASSWORD` (the Neon owner), and `DEMO_PASSWORD`.
   `PROXY_SHARED_SECRET` is generated; copy it for step 3.
3. Check the plan shown is **Free** before confirming.
4. Once it is live, `https://<service>.onrender.com/api/v1/health` must answer
   404: the API refuses everything that does not come through the proxy.
   `/actuator/health/liveness` answers 200.

### 3. Cloudflare Pages

From `frontend/`, with Wrangler signed in to the Cloudflare account:

```sh
npm ci
VITE_DEMO_PASSWORD='<the DEMO_PASSWORD>' npm run build
npx wrangler pages project create ward-admissions --production-branch main
npx wrangler pages secret put API_ORIGIN --project-name ward-admissions           # https://<service>.onrender.com
npx wrangler pages secret put PROXY_SHARED_SECRET --project-name ward-admissions  # the value from Render
npx wrangler pages deploy
```

`wrangler.toml` names the project and the build output; the Function in
`functions/api/[[path]].ts` is uploaded with the static files. The demo build
puts the shared demo password in the page, so visitors can sign in with one
click. That password is public by design and opens only the fictional demo.

### 4. Check the deployment

- The site loads while the API is asleep, then says the server is starting and
  shows the real waiting time.
- Each demo account signs in; cookies are `__Host-` and `Secure`.
- `scripts/proxy-e2e.sh` covers the same behaviour locally; the hosted run is
  checked by hand with the same list.

## Variables

| Where | Name | Secret | Notes |
| --- | --- | --- | --- |
| Render | `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | yes | The restricted `ward_api` login |
| Render | `SPRING_FLYWAY_USER`, `SPRING_FLYWAY_PASSWORD` | yes | Neon owner, migrations only |
| Render | `PROXY_SHARED_SECRET` | yes | Generated by Render, at least 32 characters |
| Render | `DEMO_PASSWORD` | no (public demo) | Shown on the demo sign-in page |
| Render | `SPRING_PROFILES_ACTIVE=demo`, `LOG_FORMAT=ecs`, `HOSPITAL_ZONE` | no | Set by `render.yaml` |
| Pages | `API_ORIGIN`, `PROXY_SHARED_SECRET` | yes | Set with `wrangler pages secret put` |

No value above is stored in the repository.
