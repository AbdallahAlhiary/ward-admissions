# The web app

A React 19 + TypeScript single-page app in `frontend/`, built by Vite into
static files. It talks only to `/api/v1/...` on its own origin: in development
Vite forwards those calls to the API, and when hosted the Cloudflare Pages
Function does ([ADR 0010](adr/0010-same-origin-api-and-sessions.md)). Every
screen reads and writes the real API and PostgreSQL. Nothing is stored in the
browser except the theme choice.

Runtime dependencies are React, React DOM, React Router and TanStack Query.
There is no component library, CSS framework, chart library, animation
library, form library or state store. The styles are one stylesheet built on CSS custom properties.

## Layout

```
src/api/         generated client, fetch wrapper, errors, queries, useAction
src/auth/        session context and the client-side copy of the role rules
src/connection/  readiness gate and "waiting for the server" banner
src/layout/      app shell, navigation, theme
src/command/     quick search
src/demo/        "Things to try" and the role switch, for the demo only
src/showcase/    the sample ward on the sign-in and start-up pages
src/charts/      occupancy ring, daily flow, bed forecast
src/ui/          dialogs, toasts, buttons, fields, tables, badges, icons
src/features/    one folder per area: admin, admissions, auth, beds, home,
                 patients, reports, worklist
src/lib/         dates and names in hospital time, bed planning arithmetic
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

On the free Render plan the API sleeps after a quiet period. Its first answer
after that has taken from 75 seconds to a little over two minutes on the
live site. The app's first call is
`GET /api/v1/health`. If no answer arrives within 2.5 seconds, it says the
server is starting and shows the real elapsed time. It keeps asking every
4 seconds and gives up after five minutes with a Try again button. Once the
app is running, any request waiting more than 4 seconds raises a banner with
the elapsed time. There are no progress estimates, and nothing pings the
server to keep it awake. The 60-second refresh of a live view only runs while
someone has that view open.

## Design

A dark navigation rail beside pale pages, one blue for actions and selection,
and colour otherwise kept for state: green for a free bed, amber for a patient
leaving soon or an urgent order, red for overdue and STAT. Out-of-service beds
are hatched as well as coloured, and every status also has a text label, so
none relies on colour alone. Light and dark themes follow the system setting
and can be switched; both are checked with axe for WCAG 2.2 AA.

Movement explains a change or it is left out: a figure counts to its new
value, a bar grows from its axis, a patient walks to their bed on the sample
ward. With "reduce motion" set in the system, nothing moves.

- **Sign-in and start-up.** Both show a small sample ward drawn in SVG that
  runs in the browser alone: press a bed to admit or discharge somebody. It
  gives a visitor something to do while the free server wakes up. It never
  calls the API, and says that it is a sample.
- **Hospital overview.** Occupancy as a ring with one segment per bed, the
  day's figures, patients in hospital with daily admissions and discharges
  (read any day with the pointer or the arrow keys), and the week ahead: how
  many beds are left if everybody leaves on their planned day and a chosen
  number of new patients arrive. The forecast is that arithmetic and nothing
  more (`src/lib/planning.ts`).
- **Bed board, as a floor plan.** Rooms with walls and a door, one tile per
  bed. A patient is moved by dragging their bed onto a free one, or with the
  Move button on a keyboard or a touch screen. Either way the transfer dialog
  opens with that bed chosen, and nothing changes until it is confirmed.
  A name and hospital number appear only on beds whose patient the user may
  open (their own patients, or their ward). Other occupied beds say "Patient
  details restricted", and administrators never see names.
- **Bed board, as a timeline.** One row per bed, one bar per stay from
  admission to planned discharge. The attending doctor pulls the end of a bar
  to another day; the usual dialog asks for confirmation.
- **Quick search** (Ctrl K or ⌘ K). Pages, actions, patients in a bed and
  registered patients, within what the signed-in role may see.
- **Things to try.** A short list per role for visitors to the demo, and a
  switch to the other two roles. It appears only when the demo is on.
- **Nurse worklist.** Pending procedures on the nurse's ward, overdue first,
  then due by time and priority, with the next day laid out on a line above
  the list. Each row has the due time, how long ago or
  how soon that is, the patient, the bed and a Done button.
- **Tables** turn into labelled stacks on narrow screens instead of
  scrolling sideways.
- **Dialogs** trap focus, close on Escape, and return focus to the button
  that opened them. Destructive actions (discharge, cancel an order, retire a
  procedure type, reset the demo) need a confirmation that names what will
  change.
- **Charts** are plain SVG with the numbers also shown as text or in a table.
  The two series colours were chosen with a colour-vision-deficiency check in
  both themes.

Each screen is a file of its own, fetched after sign-in, so a first visit loads
less. If a tab stays open across a release and asks for a file that no longer
exists, the page reloads once.

## Tests

| Suite | What it covers | Count |
| --- | --- | --- |
| `npm test` (Vitest) | fetch wrapper and error mapping, retry rules, idempotency keys, date and duration formatting, worklist ordering, census and bed forecast, the Pages Function | 27 app + 16 Function |
| `scripts/web-e2e.sh` (Playwright) | full journeys per role against the API and PostgreSQL: register, admit, transfer, order, complete, discharge, staff and ward administration, demo reset, conflicts between two users, a lost connection, a slow server, moving a patient by drag and by keyboard, the timeline, quick search, switching roles, accessibility (axe, keyboard, phone and tablet widths, both themes) | 36 per browser |
| `scripts/proxy-e2e.sh` (Playwright) | the built app behind the Function in `wrangler pages dev` on `https://ward-admissions.test`: cookie attributes, sign-in and sign-out, an expired session, a forged CSRF token, a role refusal, a cross-site write, direct access to the API, caching headers, the site's security headers | 11 per browser |

Both browser suites start their own PostgreSQL in Docker and fail on any
console error or unexpected HTTP error. They run in Chromium, Firefox and
WebKit; set `PLAYWRIGHT_IMAGE=mcr.microsoft.com/playwright:v1.65.2-noble`
to run the browsers from Playwright's image when they are not installed
locally, and `E2E_BROWSERS` / `PROXY_E2E_BROWSERS` to pick some of them.

## Known limitations

- The first visit loads about 420 kB of JavaScript (130 kB gzipped), most of it
  React and the router.
- Dragging needs a mouse or trackpad. On a touch screen the Move button and the
  date dialog do the same.
- When the API cannot be reached, a read keeps retrying for about 14 seconds
  before the error appears.
- Playwright's WebKit, used to test the live site, is close to Safari but is
  not Safari. Real Safari on iOS and macOS has not been checked.
- No offline mode: a lost connection shows an error and the user retries.
- English only, with dates in en-GB format and hospital time.
