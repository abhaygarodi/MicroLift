# MicroLift web app

The website of MicroLift: browse causes, donate through Razorpay, register, sign in, confirm an
email address and reset or change a password. Beneficiaries send their ID for the identity
check, start campaigns with a picture and documents, and follow donations, payouts and
reviews of each campaign. Administrators review campaigns and identity documents, run
payouts with two approvals, manage users, and follow reconciliation and the audit log.
Built with Next.js 16 (App Router), React 19, TypeScript, Tailwind CSS 4, React Hook Form
and Zod.

## How it talks to the API

The browser never calls the API gateway and never holds a token.

```
browser ──same origin──▶ web (Next.js server) ──Bearer token──▶ api-gateway ──▶ services
         cookies:                 adds the token from the cookie,
         ml_at, ml_rt, ml_user    forwards the browser's address
```

- **Sessions.** `POST /api/session` signs in, `DELETE /api/session` signs out,
  `POST /api/session/register` creates an account. The access token, refresh token and a
  short profile are kept in `httpOnly`, `Secure`, `SameSite=Lax` cookies; answers never
  contain a token.
- **Renewal.** When the access cookie has run out, `src/proxy.ts` renews it with the refresh
  token before the page or API call runs, so users stay signed in for the life of the refresh
  token (14 days by default).
- **API calls.** `/api/<area>/...` (`src/app/api/[...path]/route.ts`) forwards to the gateway
  for the areas `auth`, `admin`, `campaigns`, `donations`, `payouts`, `media` and
  `reconciliation`. Sign-in, registration, renewal, sign-out and webhooks are not forwarded:
  they go through the session routes or straight to the gateway.
- **Cross-site requests.** Writes (`POST`, `PUT`, `PATCH`, `DELETE`) from another origin are
  refused with `403`, on top of `SameSite=Lax` cookies.
- **Types.** Request and response types come from the OpenAPI specifications in
  `../docs/api`. After an API change run `npm run api:types` and commit the result in
  `src/lib/api/generated`.

The design decision is recorded in [ADR 0009](../docs/adr/0009-web-app-sessions-and-api-access.md).

## Settings

All read when the server starts; nothing is baked into the build, so one image runs in every
environment. None of them reaches the browser.

| Variable             | Default                        | Meaning                                                                                                  |
| -------------------- | ------------------------------ | -------------------------------------------------------------------------------------------------------- |
| `API_URL`            | `http://localhost:8080`        | The API gateway as this server reaches it (`http://api-gateway:8080` in compose)                         |
| `COOKIE_SECURE`      | on in production builds        | `false` only for a plain-http address other than `localhost`                                             |
| `TRUSTED_PROXY_HOPS` | `1`                            | Proxies of ours in front of this site that add `X-Forwarded-For`                                         |
| `STORAGE_ORIGINS`    | `http://localhost:9000`        | Where pages load pictures from and send uploads to: the S3 bucket and CDN addresses, separated by spaces |
| `PORT`, `HOSTNAME`   | `3000`, `0.0.0.0` in the image | Where the server listens                                                                                 |

`TRUSTED_PROXY_HOPS` decides which address the gateway's rate limits count. Behind one load
balancer keep `1`, and let the site be reached only through it. On a developer's machine
nothing is in front, so a caller can choose the address it is counted under; that is accepted
locally only.

## Run it

With the whole stack (from the repository root): `docker compose up --build -d`, then open
http://localhost:3000 (`WEB_PORT`).

For work on the pages, against a stack that is already running, stop the stack's copy of the
app first so the development server takes its address (email links and uploads expect it):

```bash
docker compose stop web   # from the repository root
npm ci
npm run dev               # http://localhost:3000, API_URL defaults to http://localhost:8080
```

Use Node.js 24.

## Commands

| Command                       | What it does                                                           |
| ----------------------------- | ---------------------------------------------------------------------- |
| `npm run dev`                 | Development server with hot reload                                     |
| `npm run build` / `npm start` | Production build (`.next/standalone`) and server                       |
| `npm run verify`              | Type check, ESLint, Prettier check and Jest, as the pipeline runs them |
| `npm test`                    | Jest unit tests                                                        |
| `../tests/e2e`: `npm test`    | Browser journeys in Playwright against a running stack (its README)    |
| `npm run api:types`           | Regenerate API types from `../docs/api/*.json`                         |
| `npm run format`              | Format the code with Prettier                                          |

## Layout

```
src/
  app/(site)/      public pages, campaign pages, donation panel, legal pages
  app/(site)/dashboard/  overview, account, identity check, new campaign, campaign management
  app/(site)/admin/      verification queue, payouts, users, reconciliation, audit log
  app/(auth)/      sign in, register, forgot/reset password, confirm email
  app/api/         session routes and the forwarding route to the gateway
  proxy.ts         renews expired sessions, sends signed-out users to /login
  components/      shared interface pieces (buttons, cards, form fields, header, footer)
  lib/             money, validation, dates, navigation helpers (unit tested)
  lib/server/      server-only code: settings, session cookies, API clients
  lib/api/         generated API types and the browser client
```

## Rules kept in this code

- Money is handled in paise (`amountMinor`) as integers, never as floating point. Rupee
  text is converted by `rupeesToPaise`; amounts are shown with `formatPaise` (en-IN).
- Dates are shown in Asia/Kolkata time.
- Every form field has a label, its error is linked with `aria-describedby`, and invalid
  fields are marked with `aria-invalid`.
- Nothing is kept in `localStorage` or `sessionStorage`.
- Every `<form>` has `method="post"` (ESLint enforces it). A form pressed before the page has
  hydrated is sent by the browser itself, and as a `GET` it would put the email and password in
  the address bar, the history and every access log on the way.
- A file picker keeps its purpose in its accessible name after a file is chosen
  ("Choose a picture: photo.png"), not just the file's name.
- Files go from the browser straight to storage in the media service's three steps
  (`src/lib/api/upload.ts`); storage must allow this site's address (see `docs/files.md`).
- Signing in, registering, signing out and changing a password load the next page in full
  (`loadFreshPage`). With Cache Components, Next keeps up to three recent pages alive with their
  form values; a full load makes sure nothing typed in one session survives it.
- Private documents are opened through a link fetched when the button is pressed: links last
  five minutes and every one handed out is recorded.
- Every page has a Content Security Policy with a fresh nonce (`src/proxy.ts`,
  `src/lib/server/content-security-policy.ts`). A script runs only if it carries the nonce,
  is one Next.js wrote into a prerendered page at build time (allowed by its hash, read from
  `.next/server/app` when the server starts), or is a file from this site or Razorpay's
  checkout. Injected scripts, inline event handlers and `eval` do not run; Zod is set to
  `jitless` so it does not try `new Function`. Pictures and uploads may use only
  `STORAGE_ORIGINS`, and only Razorpay may be framed. The browser tests fail on any
  violation. See [ADR 0011](../docs/adr/0011-content-security-policy-with-prerendered-pages.md).
- Administrator pages answer "not found" to everyone else (the services refuse their calls
  too). An administrator's action reloads the page's data from the services afterwards, and
  its outcome is announced in one place on the page, since the item may move to another list.

## Known gaps

- Styles may be inline (`style-src 'unsafe-inline'`): React writes style attributes. Styles
  cannot run code.
- CSP violations are not reported to a collector yet; that comes with the monitoring stack.
- `npm audit` reports moderate findings in development-only packages used by Jest's coverage
  tooling (`glob`, `minimatch`). `npm audit --omit=dev` is clean.
- Beneficiaries' bank details are not collected yet: the payout screen asks administrators to
  confirm the account with the beneficiary before making the transfer.
- Donor accounts are not listed on the users page; the account service has no list for them.
- The audit log page shows account actions (invitations, identity reviews, deletions). The
  other services write their audit records to their logs, which become searchable with the
  log stack (Loki).
- A page that decides "not found" inside a streamed section answers `200` with the not-found
  view and `noindex`, because the status is sent before the section is rendered.
- The terms, privacy and refund pages are drafts with `[BRACKETED]` places for the
  operator's legal details.
