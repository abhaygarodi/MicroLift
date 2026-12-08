# Browser journeys

Playwright drives the web app (`web/`) in Chromium the way people use it, against a running
stack. The specs cover the journeys that must keep working:

| Spec                  | Journey                                                                                                                                                                                                                                                                                                                      |
| --------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `access.spec.ts`      | Signed-out visitors are sent to sign in and back; a donor gets "page does not exist" on the administration pages and `403` from their APIs; the session lives in httpOnly cookies, never in page storage; a sign-in pressed before the page hydrates keeps the password out of the URL; writes from another site are refused |
| `donor.spec.ts`       | Register as a donor → confirm the email from the emailed link → give ₹100 to a live campaign → see it under "My donations"                                                                                                                                                                                                   |
| `beneficiary.spec.ts` | Register as a beneficiary → send an ID document → start a campaign with a picture and a document → an administrator cannot approve it until the identity is accepted → accepts the identity → approves → the campaign is public                                                                                              |
| `payouts.spec.ts`     | Administrator A prepares a payout (over the available amount is refused) and cannot approve it → administrator B approves → A records the bank reference → the beneficiary sees it paid with that reference                                                                                                                  |
| `password.spec.ts`    | Forgotten password → emailed link → new password → the old one no longer works, the new one does                                                                                                                                                                                                                             |

Unit and component tests live in `web/` (Jest); service tests live under `backend/`;
`tests/smoke/` checks the services through their APIs without a browser.

## Run it

```bash
docker compose up --build -d          # from the repository root; wait until all are healthy
cd tests/e2e
npm ci
npx playwright install chromium       # once per machine
npm test                              # headless; npm run test:headed to watch it
npm run report                        # opens the HTML report of the last run
```

On a local stack nothing else is needed: the address of the web app and the administrator
login are read from the repository's `.env`. They are never printed or written to a report.

### Settings

| Variable                                | Default                                   | What it is                                   |
| --------------------------------------- | ----------------------------------------- | -------------------------------------------- |
| `E2E_BASE_URL`                          | `http://localhost:${WEB_PORT}` (3000)     | The web app under test                       |
| `E2E_MAIL_URL`                          | `http://localhost:8025`                   | Mailpit, where the stack's emails are caught |
| `E2E_ADMIN_EMAIL`, `E2E_ADMIN_PASSWORD` | `MICROLIFT_BOOTSTRAP_ADMIN_*` from `.env` | An administrator that can invite others      |
| `E2E_ENV_FILE`                          | `../../.env`                              | Another `.env` to read the defaults from     |

## Before you run it

- **Never point it at production.** It creates accounts, campaigns, donations and payouts.
  Every account it makes has an `e2e.…@example.org` address, so the data is easy to find.
- **Paying needs the stand-in payment provider.** With `PAYMENT_GATEWAY=fake` in `.env` the
  donor's payment and the payout journey run in full. With Razorpay the donor journey stops
  once Razorpay's checkout has opened (noted in the report), and the payout journey is
  skipped: Razorpay's own checkout window is not something tests should drive. To switch only for a run:
  `PAYMENT_GATEWAY=fake docker compose up -d donation-service`, and back afterwards without the
  variable.
- **Emails must reach Mailpit.** Confirmation, password and invitation links are read from it.

## How it works

- `global-setup.ts` checks that the app answers, signs in the configured administrator, and
  invites two administrators for this run through the app (A and B, because a payout needs two
  different people). Each sets a password from the emailed link. Their sessions are saved in
  `.auth/` (git-ignored) and used by the specs. `global-teardown.ts` deletes both accounts.
- Every spec imports `test` from `support/test.ts`, which fails a test when the site's
  Content Security Policy blocked anything in its pages: a blocked script often means a page
  that silently stops working.
- A file or option chosen right after a full page load can land before the page is ready
  and go unnoticed. Such steps retry until the page reacts (`toPass`); a file is cleared
  before it is chosen again, since choosing the same file twice is no change.
- Test data is made through the app's own `/api` routes (`support/api.ts`) with a same-site
  `Origin`, as a signed-in browser would make it. The journey under test is always done in the
  page itself.
- Specs run one at a time (`workers: 1`): the gateway limits sign-ins and registrations per
  address, and the helpers wait and retry when they get `429`.
- A donation reaches the campaign's total through the outbox and the message broker, so the
  payout spec waits until the total shows it (`untilRaised`) before opening the payout screen.
- Failures keep a trace, a screenshot and the page's accessibility snapshot in `results/`
  (git-ignored). `npx playwright show-trace <file>` replays a trace step by step. A JUnit report
  is written to `results/junit.xml` for the pipeline.
