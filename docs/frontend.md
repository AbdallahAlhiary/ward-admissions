# The web app

A React 19 + TypeScript single-page app in `frontend/`, built by Vite into
static files. It talks only to `/api/v1/...` on its own origin: in development
Vite forwards those calls to the API, and when hosted the Cloudflare Pages
Function does ([ADR 0010](adr/0010-same-origin-api-and-sessions.md)). Every
screen reads and writes the real API and PostgreSQL. Nothing is stored in the
browser except the theme choice.

Runtime dependencies are React, React DOM, React Router and TanStack Query.
There is no component library, CSS framework, chart library, form library or
state store. The styles are one stylesheet built on CSS custom properties.

## Layout

```
src/api/         generated client, fetch wrapper, errors, queries, useAction
src/auth/        session context and the client-side copy of the role rules
src/connection/  readiness gate and "waiting for the server" banner
src/layout/      app shell, navigation, theme
src/ui/          dialogs, toasts, buttons, fields, tables, badges, icons
src/features/    one folder per area: admin, admissions, auth, beds, home,
                 patients, reports, worklist
src/lib/         formatting of dates, durations and names in hospital time
proxy/, functions/  the Pages Function (see docs/security.md)
e2e/             browser journeys against the real API
e2e-proxy/       the built app behind the Function in wrangler, over HTTPS
```

## The typed client

`docs/api/openapi.json` is produced by a backend test from the controllers
(springdoc runs only in tests). `npm run api:generate` turns it into
`src/api/generated.ts`: one function per operation and one type per schema,
using a small script (`scripts/generate-api.mjs`) instead of a generator
package. `npm run api:check` fails if the two have drifted, so a changed
endpoint shows up as a type error in the app rather than at run time.

## Server state

TanStack Query holds everything that came from the server. There is no other
cache and no copy of business data in React state.

- **Reads** are retried only when the API could not answer: network failure,
  timeout, 502/503/504, or a `BUSY` refusal. That is three tries at 2, 4 and
  8 seconds, or the server's `Retry-After`. A 4xx answer is shown at once.
- **Live views** (bed board, worklist, home pages) refetch every 60 seconds
  while the tab is visible, and when the window regains focus. The bed board
  shows when it was last updated and has a Refresh button.
- **Writes** go through `useAction`. It is never retried automatically. Each
  submission carries an `Idempotency-Key`; if the user tries again with the
  same input after a timeout, the same key is sent, so the server applies the
  change once. Changed input gets a new key. Version-checked writes send the
  version the user was looking at, and a `STALE_VERSION` conflict asks the
  user to reload rather than overwriting someone else's change.
- After a write, the affected queries are invalidated and read again. The
  success message is shown only after the server has answered with success.

## Errors

`src/api/http.ts` turns every non-2xx answer into an `ApiError` carrying the
RFC 9457 `code`, `detail`, field errors and request id. Forms show field
errors beside the fields and the rest in an alert. Every error message offers
the request id, so a report can be matched to the server log. A 401 on any
call except `/auth/session` ends the session in the app and goes to the
sign-in page with "Your session has ended". A 403 shows a plain refusal and
the reason the server gave. The app never retries a refused request.

## Sign-in and session

The session is an HttpOnly cookie set by the API. The app cannot read it,
and keeps no token in `localStorage` or `sessionStorage`. On load it asks
`GET /api/v1/auth/session`, which answers `signedIn: false` instead of a 401.
The CSRF token is read from the `XSRF-TOKEN` cookie (`__Host-XSRF-TOKEN` when
hosted) and sent as a header on every write. A user with a temporary password
is held on the password page until they change it, which the server also
enforces.

The client hides navigation and buttons that a role cannot use
(`src/auth/permissions.ts`), but that is only so people are not offered
things that will fail. Every rule is enforced by the API, and the tests check
the refusals come through to the browser.

## Waking a sleeping server

On the free Render plan the API sleeps after a quiet period and takes up to
about a minute to answer the first request. The app's first call is
`GET /api/v1/health`. If no answer arrives within 2.5 seconds, it says the
server is starting and shows the real elapsed time. It keeps asking every
4 seconds and gives up after two minutes with a Try again button. Once the
app is running, any request waiting more than 4 seconds raises a banner with
the elapsed time. There are no progress estimates, and nothing pings the
server to keep it awake. The 60-second refresh of a live view only runs while
someone has that view open.

## Design

The palette is a deep teal for actions, a blue for "occupied" and green for
"available", amber and red for urgent and overdue. Out-of-service beds are
hatched as well as coloured, and every status also has a text label, so none
relies on colour alone. Light and dark themes follow the system setting and
can be switched; both were checked with axe for WCAG 2.2 AA contrast.

- **Bed board.** One card per bed, grouped by ward and room, with a ward
  occupancy bar. A name and hospital number appear only on beds whose patient
  the user may open (their own patients, or their ward). Other occupied beds
  say "Patient details restricted", and administrators never see names.
  Filters for available, occupied, leaving soon and out of service, and a
  search by bed, name or hospital number. On a phone the rooms stack into one
  column.
- **Nurse worklist.** Pending procedures on the nurse's ward, overdue first,
  then due by time and priority. Each row has the due time, how long ago or
  how soon that is, the patient, the bed and a Done button.
- **Tables** turn into labelled stacks on narrow screens instead of
  scrolling sideways.
- **Dialogs** trap focus, close on Escape, and return focus to the button
  that opened them. Destructive actions (discharge, cancel an order, retire a
  procedure type, reset the demo) need a confirmation that names what will
  change.
- **Charts** are plain SVG with the numbers also shown as text or in a table.

## Tests

| Suite | What it covers | Count |
| --- | --- | --- |
| `npm test` (Vitest) | fetch wrapper and error mapping, retry rules, idempotency keys, date and duration formatting, worklist ordering, bed filters, the Pages Function | 20 app + 16 Function |
| `scripts/web-e2e.sh` (Playwright) | full journeys per role against the API and PostgreSQL: register, admit, transfer, order, complete, discharge, staff and ward administration, demo reset, conflicts between two users, a lost connection, a slow server, accessibility (axe, keyboard, phone and tablet widths, both themes) | 28 per browser |
| `scripts/proxy-e2e.sh` (Playwright) | the built app behind the Function in `wrangler pages dev` on `https://ward-admissions.test`: cookie attributes, sign-in and sign-out, an expired session, a forged CSRF token, a role refusal, a cross-site write, direct access to the API, caching headers | 10 per browser |

Both browser suites start their own PostgreSQL in Docker and fail on any
console error or unexpected HTTP error. They run in Chromium, Firefox and
WebKit; set `PLAYWRIGHT_IMAGE=mcr.microsoft.com/playwright:v1.65.2-noble`
to run the browsers from Playwright's image when they are not installed
locally, and `E2E_BROWSERS` / `PROXY_E2E_BROWSERS` to pick some of them.

## Known limitations

- One JavaScript bundle of about 500 kB (150 kB gzipped). Splitting it by
  route would help a first visit on a slow phone.
- When the API cannot be reached, a read keeps retrying for about 14 seconds
  before the error appears.
- A registered patient's details cannot be corrected in the app until the
  patient is admitted, because the API only lets the care team edit them.
- WebKit in Playwright is close to Safari but is not Safari. Real Safari on
  iOS and macOS still needs a check on the hosted site.
- No offline mode: a lost connection shows an error and the user retries.
- English only, with dates in en-GB format and hospital time.
