# Changelog

All notable changes are recorded here. The format follows
[Keep a Changelog](https://keepachangelog.com/) and versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Security
- The AWS account gets its safety settings before anything else is built in it:
  - S3 public access blocked for the whole account;
  - new disks encrypted;
  - new EC2 instances must use IMDSv2;
  - a password policy;
  - the external-access analyzer;
  - an audit trail of every action in every region, encrypted, signed and kept for a year;
  - budget emails at 50%, 80% and 100% of the monthly limit.

  Signing in uses `aws login` (credentials that last 15 minutes and renew for up to 12
  hours), so nobody keeps an access key on disk. See ADR 0013.
- Every image runs as user 10001 (given by number, so Kubernetes can enforce `runAsNonRoot`),
  cannot change its own code, and installs the operating system's security fixes when it is
  built. The local stack now runs every service with a read-only file system (only `/tmp`
  and the web app's cache are writable), no Linux capabilities and no privilege escalation,
  as the Helm chart does. The first image scans found 9 HIGH vulnerabilities with fixes in
  the Alpine packages (BusyBox, OpenSSL) and 20 in npm's `tar` in the Node.js image; the
  fixes are installed at build time and the web image no longer ships npm, npx, Corepack
  or Yarn. See ADR 0012.
- Pages of the web app now have a full Content Security Policy. A script runs only if it
  carries the page's fresh nonce, is one Next.js wrote into a page at build time (allowed by
  its hash), or is a file from the site itself or from Razorpay's checkout. Injected scripts,
  inline event handlers and `eval` no longer run. Pictures and uploads are limited to the
  storage addresses (`STORAGE_ORIGINS`), and frames to Razorpay. Every browser test fails on
  a violation. See ADR 0011.
- The campaign service keeps two rules that only the administrator screens kept before. A
  campaign goes live only once its beneficiary's identity document has been accepted: the
  service asks the auth service (`GET /internal/users/{id}/identity`, administrators only,
  not routed by the gateway) and refuses with `409`, or `502` if it cannot find out. A
  campaign that has received money can no longer be deleted (`409`); it is taken down
  instead. See ADR 0010.
- Every form in the new web app is sent with `POST`. A form pressed before the page had
  finished loading was sent by the browser as a `GET`, which put the email and password in
  the address bar, the browser history and access logs. An ESLint rule now refuses a form
  without `method`, and a browser test signs in before the page is ready and checks the
  address.
- The new web app keeps the session in `httpOnly`, `Secure`, `SameSite=Lax` cookies and
  calls the API from its own server. Browser JavaScript never sees a token, and nothing is
  stored in `localStorage`. Writes from another origin are refused with `403`.
- The gateway counts rate limits by the browser's address, which the web app passes on in
  `X-Forwarded-For` (`TRUSTED_PROXY_HOPS=1`), instead of by the web server's address.
- The web app sends `X-Frame-Options: DENY`, `frame-ancestors 'none'`, `nosniff`, a
  referrer policy, a permissions policy and HSTS with every answer.
- Identity and verification documents can now be kept privately: the media service stores
  them in a separate bucket and opens them only through a link valid for five minutes,
  given to the owner or an administrator. To anyone else the document does not exist, and
  every link handed out is recorded (`GET /api/media/documents/{id}/access-log`).
- An uploaded file is accepted by what it is, not by what it is called: the service reads
  the first bytes and the size from storage before the file becomes usable.
- A KYC document, a campaign document and a campaign picture are accepted only if they are
  finished uploads of the right kind made by the user they are for. Any other address,
  somebody else's file included, is refused with `400`. Before this any text was stored as
  the document's address, and a campaign could show a picture from any website.
- An account that has not submitted a KYC document can no longer be marked as verified.
- The auth and campaign services no longer store or serve files. `POST
  /api/auth/upload-kyc`, `GET /api/auth/kyc-files/{name}` and `POST
  /api/campaigns/{id}/upload-document` are removed.
- Email verification: registration emails a single-use confirmation link;
  `POST /api/auth/verify-email` confirms the address and `emailVerified` is reported at
  sign-in.
- Password reset by emailed link (`forgot-password`, `reset-password`) and password change
  for signed-in users. Both sign out every device and tell the user by email. The answer to
  `forgot-password` never reveals whether an address has an account.
- Administrator audit trail: KYC decisions, account deletions, KYC document views, campaign
  approvals and deletions and payout actions are recorded with the actor. The auth service
  stores its entries in `audit_events` and serves them at `GET /api/admin/audit`.
- Sessions: sign-in returns a refresh token (stored only as a hash) next to the access
  token. `POST /api/auth/refresh` rotates it; reusing an old one ends the whole session.
  `POST /api/auth/logout` cancels the access token at once and ends the session.
- Cancelled access tokens are listed in Redis and refused by the gateway. Deleting an
  account cancels all of its tokens.
- Five failed sign-ins for an email address lock it for 15 minutes (`429`).
- The gateway rate-limits every route, with a much smaller budget for sign-in,
  registration and token renewal.
- Every service now checks the caller. Campaign, donation and media endpoints, which
  accepted any request, require a valid access token and enforce roles and ownership.
  See `docs/security/access-rules.md`.
- Access tokens are RS256 JWTs signed with a private key that only the auth service holds
  (`JWT_PRIVATE_KEY`); other services verify them with its published public key. Tokens
  carry the user ID, roles and KYC status, and no longer the email. The shared HMAC secret
  (`JWT_SECRET`) and the jjwt library are gone.
- The gateway refuses any request without a valid token except a short list of public
  paths, and answers CORS itself for the web app's address only.
- Users can act only on their own campaigns, donations, payouts and KYC. Campaign approval,
  deletion and payouts are for administrators.
- `PUT /api/campaigns/{id}/add-funds`, which let anyone raise a campaign's total, is
  removed. No endpoint changes a total any more; only captured donations do.
- Anonymous donors stay hidden from everyone but themselves and administrators;
  verification documents and unapproved campaigns are hidden from the public; another
  user's profile shows the name only.
- Login gives the same answer, in the same time, for a wrong password and an unknown email.
- Uploading a new KYC document resets the account to unverified until it is reviewed.
- User responses no longer contain the password hash or security internals.
- Removed `POST /api/donations`, which recorded a successful donation with no payment.
- Uploaded files are stored under generated names; file names can no longer escape the
  upload folder, and only images and PDFs are accepted.
- A missing or invalid token is answered with 401 and a missing role with 403.
- Public registration can no longer create administrator accounts.
- Removed the accounts that were seeded with fixed passwords at every start; the first
  administrator is now created from environment variables.
- KYC upload endpoints now require a login.
- Removed the unauthenticated `/api/campaigns/fix-legacy-images` endpoint.
- Removed fallback values for the token signing key and database password; services refuse
  to start without them.
- Removed committed credentials, uploaded files, logs and IDE metadata from the tree.

### Added
- Local CI (`ci/local`, see `docs/ci/local.md` and ADR 0016): Jenkins with one build agent,
  SonarQube Community Build with PostgreSQL, and Nexus Community Edition run in Docker on the
  development machine and run the real pipeline.
  - Set up only from repository files: the controller image with plugins locked to exact
    versions (`ci/jenkins/plugins.lock.txt`, `ci/jenkins/lock-plugins.sh`), the agent image
    (JDK 21, Node.js 24, git, the Docker CLI with buildx), and `ci/jenkins/casc.yaml`
    (Configuration as Code: users, agent, credentials, SonarQube server, and the multibranch
    job in Job DSL).
  - `ci/local/up.sh` writes random passwords to a git-ignored `ci/local/.env` and sets up
    each tool through its API: new admin passwords, a SonarQube user `jenkins` with a token,
    a signed webhook for quality gate results, and in Nexus no anonymous access, a Docker
    registry `microlift-images` whose tags cannot be overwritten, and a user `ci` that may
    push only there and to the Maven repositories. Secrets never appear on a command line
    or in the output.
  - The controller starts the agent over SSH and checks its host key. The agent builds on
    the machine's Docker engine, with its work folder and caches at the same path on both,
    so tools and Testcontainers can mount them.
  - `ci/local/build.sh [branch]` runs the pipeline and streams its log. Nothing starts a
    build by itself, because the app stack and a build do not fit in memory together.
  - Nexus' licence is accepted only with `up.sh --accept-nexus-eula`, after the owner has
    read it. Until then the pipeline skips its Publish stage (`MICROLIFT_PUBLISH`), so a
    build can pass without publishing.
  - `up.sh` can be run again. It refuses while Jenkins is building, since it restarts
    Jenkins, and it leaves the other containers as they are until it starts each one.
  - SonarQube refuses webhooks to private addresses unless they are allowed, so `up.sh`
    allows the address range of the CI network (`sonar.validateWebhooks.allowedAddresses`)
    and nothing else. A run with Jenkins already started used to fail there.
  - Testcontainers reaches the tests' containers at `host.docker.internal`, because Docker
    Desktop opens their ports on the computer rather than inside its VM.
  - `ci/local/seed-caches.sh` fills the agent's cache from this machine's downloads (Maven's
    packages, and the npm packages named in the lock files) for a first build on a slow
    connection.
- SonarQube analysis of the web app (`ci/scripts/sonar-web.sh`, project `microlift-web`) with
  Jest's coverage. The backend's analysis now has coverage too: JaCoCo records the unit and
  integration tests (`target/site/jacoco/jacoco.xml`).
- A minimum test coverage per backend module, checked by JaCoCo in `./mvnw verify`: 90% of
  lines and 70% of branches (`microlift-common`: 60% and 65%, as most of it is exercised by
  the services' tests). Set a little under what the modules have, so a change that drops
  tests fails the build.
- The pipeline publishes the parent POM and `microlift-common` to a Maven repository (Nexus'
  `maven-snapshots` or `maven-releases`), next to the images.
- A load test (`tests/load`, k6 2.4.0 pinned by digest, run by `ci/scripts/load-test.sh`):
  visitors browsing and donors giving at the same time after a warm-up, with the plan's
  limits (page views p95 under 300 ms, order creation p95 under 800 ms, errors under 0.1%).
  Afterwards it checks that every campaign total equals its captured donations, and that
  no event is left in the outbox, no message in a queue and nothing new in a dead-letter
  queue. On the development machine (8 CPUs shared by the whole stack) it passes at 100
  page views and 5 donations a second (p95 67 ms and 140 ms) and saturates at 200; the
  money matched in every run. Results and follow-ups in tests/load/README.md.
- Emails about refunds and payouts. When a donation is refunded, the donor gets a
  confirmation and the beneficiary a notice that does not name the donor. When a payout is
  recorded as paid, the donation service publishes a `payout.paid` event (through the
  outbox, in the same transaction) and the beneficiary is emailed the amount and the bank
  reference. Each event is emailed once however often it is delivered; the new queue
  `auth.payout-mail` has its own dead-letter queue, covered by the DeadLetters alert.
- `GET /api/campaigns/summary` (public): campaigns open and fully funded, what they raised,
  and open campaigns per category. `GET /api/campaigns/payable` (administrators): the
  campaigns a payout can be prepared from, for the payouts page.
- Monitoring (`deploy/observability`, in the local stack; see docs/observability.md and
  ADR 0014):
  - metrics from every service on a management port (9464) that is not reachable from
    outside, and business metrics from the donation service: donations by outcome,
    payment notifications by outcome, mismatching payments, events waiting in the outbox,
    stuck donations, the last reconciliation;
  - 15 Prometheus alert rules, each with a runbook in `docs/runbooks` and unit tests,
    sent by Alertmanager as email (to Mailpit locally), grouped, with resolved messages,
    and with undelivered events held back while the broker is down;
  - JSON log lines (Elastic Common Schema) collected by Grafana Alloy into Loki, each with
    the trace ID of its request;
  - traces with OpenTelemetry in Jaeger v2, across RabbitMQ from the sender of an event to
    its receivers;
  - Grafana with two dashboards (services; donations and payments), linking logs and traces
    both ways;
  - a pipeline stage, `ci/scripts/check-observability.sh`, that checks every monitoring
    configuration, runs the alert rule tests and parses every dashboard query.

  Fault drills on the local stack (a forged payment notification, a stopped service, the
  broker stopped while a donation was paid) each raised their alert and email, and the
  donation's event arrived once the broker was back.
- Terraform for AWS in `infra/terraform`:
  - `bootstrap` creates the state bucket: one state per module, S3 locking, its own KMS key,
    versions kept for recovery;
  - `stacks/global` holds the account baseline and one ECR repository per service, with tags
    that cannot be overwritten, a scan on each push and KMS encryption;
  - `tf.sh` runs Terraform from pinned images and applies only a plan saved with `plan`;
  - `ci/scripts/check-terraform.sh` checks formatting, validity and Trivy misconfigurations,
    and runs as a new pipeline stage.
- One Helm chart for every service (`deploy/helm`): values per service, a schema that refuses
  unknown keys and unsafe settings, startup/liveness/readiness probes, rolling releases that
  keep capacity, PodDisruptionBudgets, autoscaling, NetworkPolicies that admit only each
  service's known callers, and secrets read key by key from a Kubernetes Secret.
  See `deploy/helm/README.md` and ADR 0012.
- The pipeline: a `Jenkinsfile` whose stages run scripts in `ci/scripts` that also run on a
  developer's machine. Secrets in commits (gitleaks), breaking API changes (oasdiff),
  vulnerable dependencies, Dockerfiles, the chart and every image (Trivy), the Kubernetes
  objects (kubeconform), an SBOM for each image, and publishing to ECR with the SBOM
  attached. Every tool runs from a Docker image pinned by digest. `ci/jenkins/lint.sh` checks
  the Jenkinsfile with Jenkins' own validator. See `docs/ci/pipeline.md`.
- The backend image carries its own health check; it takes the service's port as a build
  argument (`PORT`).
- `deploy/helm/local-cluster/up.sh` tries the chart in a throwaway Kubernetes cluster (k3s in
  Docker) with the restricted Pod Security Standard enforced, and forwards the web app and
  the gateway to the usual local addresses, so the live checks and browser tests run
  against it.
- New web app in `web/` (Next.js 16, React 19, TypeScript, Tailwind CSS 4, React Hook Form,
  Zod), in the new teal design: home page, causes list with category filters, campaign page
  with Razorpay checkout, registration as donor or beneficiary, sign-in, email
  confirmation, forgot and reset password, a dashboard of the user's donations and
  campaigns, and draft terms, privacy and refund pages. Sessions renew without the user
  noticing. See `web/README.md` and ADR 0009.
- API types for the web app are generated from the OpenAPI specifications in `docs/api`.
- Beneficiary screens in the new web app: identity check (send an ID document, see its
  review state, open it), start a campaign (details, goal, end date, picture and verification
  documents with their kind), and a page per campaign with its review progress, money raised,
  paid out and available, payouts with bank references, recent donations and documents, where
  more documents can be added.
- Account page: profile, email confirmation state and password change (signs out everywhere).
- Administrator screens in the new web app (`/admin`): a verification queue of campaigns and
  identity documents waiting, oldest first, with the campaign's facts, story, picture,
  documents and the beneficiary's identity side by side; approve, reject, take down or
  delete a campaign; accept or refuse an identity document. Payouts: prepare one against the
  money a campaign has available, approve it as a second administrator, record the bank
  transfer reference, or reject it with a reason. Users: beneficiaries with their identity
  state, administrators, invitations and account deletion. Reconciliation: the latest
  checks, a "check now" button and each check's findings. Audit log of account actions,
  page by page. The header's "Admin" button leads there.
- Uploads go from the browser straight to storage with the media service's signed links;
  the local storage allows the new web app's address (`STORAGE_CORS_ALLOWED_ORIGINS`).
- `web` service in `compose.yaml` on port 3001 (`WEB_V2_PORT`), with a container health
  check at `/healthz`; the image runs as a non-root user.
- Jest unit tests for money, validation, dates, statuses, audit records, navigation and
  forwarding rules (109 tests).
- Browser journeys in Playwright (`tests/e2e`, 9 tests), run in Chromium against the running
  stack: donor registration, email confirmation and donation; beneficiary identity check,
  new campaign and its approval by an administrator; a payout prepared by one administrator,
  approved by another and paid with a bank reference; password reset by emailed link; and
  access checks (sign-in redirects, administrator pages and APIs refused to a donor, session
  only in `httpOnly` cookies, cross-site writes refused). The suite invites its own two
  administrators and deletes them afterwards. They replace the four specs in `frontend/tests`,
  which go with the old app.
- The media service keeps files in S3-compatible object storage (Amazon S3 in production,
  RustFS in the local stack and in tests) and their records in its own database
  (`microlift_media`). Uploads go straight from the browser to storage in three steps:
  `POST /api/media/uploads`, `PUT` to the returned link, `POST
  /api/media/uploads/{id}/complete`. See `docs/files.md`.
- `GET /internal/media/files/{id}` on the media service (not routed by the gateway), for
  services that need to check a file before accepting it.
- `POST /api/campaigns/{id}/documents` attaches an uploaded document to a campaign.
- The web app's donate button pays through Razorpay's checkout: it creates an order on the
  server, opens Razorpay's payment page and has the server confirm the payment with
  Razorpay. With the stand-in provider it pays the stand-in instead. Verified end to end in
  Razorpay test mode.
- `storage` (RustFS) and `db-setup` in the local stack. `db-setup` creates any missing
  database and user at every start, so a new service no longer needs an empty MySQL volume.
- A nightly reconciliation in the donation service. It compares every campaign's raised
  total with the ledger, looks for events that were never sent and for payouts that exceed
  a campaign's money, and checks each donation of the last 48 hours against the payment
  provider. Findings are stored and logged as an error; a comparison that could not be
  made is reported as such and never as "nothing wrong". Administrators read the runs at
  `GET /api/reconciliation/runs` and start one with `POST /api/reconciliation/runs`.
- `GET /internal/campaigns/raised-totals` on the campaign service (not routed by the
  gateway): raised totals for the reconciliation.
- `V5__reconciliation.sql` in the donation service.
- Donation emails: when a donation is captured the donor gets a receipt and the beneficiary
  a notice, sent by the auth service from the `donation.captured` event. An anonymous donor
  is not named to the beneficiary, and a repeated event sends nothing twice.
- A catch-up job for donations stuck in `PENDING`: it asks the payment provider what
  happened to each order, captures what was paid and closes what nobody paid after an hour.
- Payouts belong to a campaign and can never exceed the money it has: captured donations,
  less the provider's fees, less every other payout paid or waiting. `POST /api/payouts`
  takes the campaign and an amount in paise.
- Two-administrator approval of payouts: the approver is never the requester, enforced in
  code and by a database constraint.
- `PUT /api/payouts/{id}/paid` records the bank reference of the transfer and
  `PUT /api/payouts/{id}/reject` withdraws a payout that has not been paid.
- `GET /api/payouts/campaign/{id}/funds`: received, fees, paid out, set aside and available,
  for the campaign's beneficiary and administrators.
- Administrators can invite another administrator (`POST /api/admin/administrators`), who
  chooses their own password from an emailed link. `GET /api/admin/administrators` lists them.
- `V3__payouts_per_campaign.sql` in the donation service.
- Real payments through Razorpay. `POST /api/donations/orders` creates an order from an
  amount the server has checked, the donor pays on Razorpay's checkout, and
  `POST /api/donations/confirm` captures the donation only after the provider itself
  reports the money as taken for that order, amount and currency. See `docs/payments.md`.
- Payment webhook at `POST /api/v1/webhooks/razorpay`, signature-checked over the exact
  bytes received, so a donation counts even if the donor closes the browser. Repeated
  notifications are recognised and applied once.
- Donation limits (₹10 to ₹5,00,000 by default), an `Idempotency-Key` header for retried
  orders, and a refusal to donate to your own campaign.
- Donation states `PENDING`, `CAPTURED`, `FAILED`, `REFUNDED`; the provider's fee and tax
  are recorded on each captured donation; full refunds reported by the provider reduce the
  campaign total.
- RabbitMQ in the local stack (`rabbitmq:4-management-alpine`). A captured donation is
  written together with an outbox row in one transaction, published with broker
  confirmation, and applied to the campaign total exactly once (`campaign_contributions`).
  Events that cannot be applied go to a dead-letter queue.
- A stand-in payment provider (`PAYMENT_GATEWAY=fake`) for local development and tests. It
  signs the way Razorpay does, moves no money, and refuses to start under a production
  profile.
- A broker outage drill in `tests/smoke`: donations made while RabbitMQ is stopped are
  counted exactly once after it returns.
- Live checks in `tests/smoke`: one script that exercises the running stack through the
  gateway (accounts, campaigns, payments, emails, access rules, sessions).
- `V2__money_path.sql` in the donation service and
  `V2__amounts_in_paise_and_contributions.sql` in the campaign service.
- Mailpit in the local stack: every email is caught and readable at http://localhost:8025.
- `V3__email_verification_password_reset_audit.sql` in the auth service.
- Redis in the local stack (`redis:7-alpine`, no persistence) for cancelled tokens,
  failed-login counts and request counters.
- `V2__refresh_tokens.sql` in the auth service.
- Access-rule tests: each service is called on every endpoint as an anonymous caller, a
  donor, the owner, another user and an administrator, and as holders of expired, forged
  and foreign tokens. Gateway security tests cover public paths, token checks and CORS.
- Checkstyle runs in every build and fails it on a violation (`backend/config/checkstyle`).
- OpenAPI specifications committed under `docs/api`.
- `microlift-common` module shared by the servlet services: one error format (RFC 9457
  problem details), input validation and OpenAPI documentation.
- API documentation: each service publishes `/v3/api-docs`, and the gateway serves one
  Swagger UI for all of them at `/swagger-ui.html`.
- Request validation on every endpoint, reported field by field with HTTP 400.
- API integration tests that call each running service over HTTP against MySQL 8.4.
- Flyway migrations own the database schema of the auth, campaign and donation services
  (`V1__baseline.sql` each); Hibernate now only validates it.
- Integration tests that start each service against an empty MySQL 8.4 in a container and
  prove the migrations, constraints and repositories.

### Removed
- The old React/Vite app (`frontend/`) and its compose service, with its browser-side
  EmailJS emails and its `VITE_*` settings. The web app in `web/` has every screen it had;
  its four Playwright specs are replaced by `tests/e2e`.
- The API kept only for the old app: `POST /api/donations/create-payment-intent` and
  `POST /api/donations/verify` (mock payment steps), `POST /api/payouts/request` (rupees in
  the query; use `POST /api/payouts`), `POST /api/media/upload` (one-request upload; use the
  three steps), the rupee fields `amount`, `goalAmount` and `raisedAmount` in responses, the
  rupee `amount` and the `isAnonymous` spelling in `POST /api/donations/orders`, and
  `username` in user responses. Every amount in the API is now in paise.

### Fixed
- The nightly reconciliation compared at most 2,000 payments with Razorpay, one call each, and
  ended as `INCOMPLETE` whenever more donations were captured in 48 hours (as after the load
  tests; in production, from about 1,000 donations a day). It now reads Razorpay's list of
  payments, 100 to a call, and compares every captured donation against it. Only a payment
  missing from the list is asked about on its own. The setting `max-payments` is replaced by
  `provider-page-size` (default 100, Razorpay's limit).
- A reconciliation run with more than 500 discrepancies counted a comparison that could not
  be made but did not keep it, so nobody could see which one or why. Comparisons that could
  not be made are now kept apart from discrepancies, up to 100 per run.
- One page of Razorpay's payment list that did not come left every donation of the night
  uncompared. A page is now asked for twice more after a growing pause
  (`provider-retry-pause`, default 2 s). If it still does not come, the donations missing
  from what was read are asked about one at a time (at most 2,000 in a run), and only those
  that could not be asked about are reported as not checked.
- A web build could pass `npm ci` without the compiler Next.js needs on Linux: npm skips a
  package built for one system without an error when its download fails. `npm run
  check:install` (in the pipeline and the web image) fails when any such package for the
  system is missing, and local CI gives npm 30 minutes per download.
- Coverage counted earlier builds' tests too: JaCoCo adds to `target/jacoco.exec`, which a
  kept Jenkins workspace keeps. The file is removed at the start of each build, and the
  pipeline runs `clean verify`. `-DskipITs` no longer fails on the coverage minimum, which
  needs the integration tests.
- The SonarQube stage waited for the backend's quality gate twice and never for the web
  app's. Jenkins links the first analysis report below the folder it starts in, so each
  analysis now starts in its own folder; and the web scanner kept its report inside its
  container (`/tmp/.scannerwork`), so it now writes it to `web/.scannerwork`.
- The Terraform stage failed on every build after the first in a kept Jenkins workspace:
  Terraform ran as root in its container and left `.terraform` folders the next build could
  not delete. Its data folder now stays inside the container.
- `push-image.sh` took any failure to read the registry (a refused sign-in, a registry that
  does not answer) for "not published yet" and pushed anyway; it now stops with the
  registry's error. It reads the pushed digest from the registry rather than from Docker,
  which can name another digest, and attaches the SBOM to an image published by an earlier
  build that stopped before attaching it.
- `ci/jenkins/lock-plugins.sh` could write the plugin versions of an earlier run: Docker
  reused its cached answer to "newest". Neither it nor `lint.sh` nor the Jenkins images
  download Docker's Dockerfile reader any more (`# syntax` lines), which failed on a slow
  connection.
- `backend/mvnw` was not executable in git (a Windows checkout does not record it), so
  `./mvnw` failed on every Linux machine, Jenkins' agents included.
- The secret scan of the whole history (a branch's first Jenkins build) always failed on four
  findings in the original project's commits: a Stripe key, the old JWT secret, and a token
  in the old README. They are listed in `.gitleaksignore` by exact fingerprint until the
  Phase 0 history clean-up removes those commits. The Stripe key and the JWT secret are
  still to be treated as leaked. Locked Jenkins plugin versions, which look like random keys,
  are allowed in `.gitleaks.toml`, but only as `name:version` lines in that one file.
- A request could wait 50 to 60 seconds in the gateway without ever reaching a service (seen
  a few times in load tests, until the caller gave up). The gateway waited forever for a
  service's answer and kept idle connections to the services forever. Now a service has 15
  seconds to answer (longer than one call it makes itself, such as Razorpay's 13; confirming a
  donation can make two, and a `504` there still leaves the donation to be recorded by
  Razorpay's notification or the job that settles pending donations); idle
  connections close after 10 seconds and none lives longer than 5 minutes; and every
  request has a 20-second deadline covering the gateway's own steps as well. Past either
  limit the caller gets `504` and a warning names the request (`GATEWAY_RESPONSE_TIMEOUT`,
  `GATEWAY_REQUEST_DEADLINE`).
- The first request to a service after it started took 10 to 15 seconds on a busy machine,
  so the first sign-in after a restart failed in the web app, which waits 10 seconds. Each
  service now sends itself a few requests that change nothing while it starts, before it
  reports ready (`microlift.warm-up.requests`); the campaign service, for example, reads
  its lists and summary.
- RabbitMQ's health check started a whole Erlang runtime every 10 seconds, which kept two
  CPU cores busy each time on a busy machine; it now checks that the broker accepts
  connections. A service starting slowly is no longer reported unhealthy before it could
  finish: failures in the first 5 minutes do not count, and it is checked every 5 seconds
  until it answers.
- One event the broker had no queue for held back every event behind it in the outbox: the
  whole batch was sent again every second (so consumers received duplicates, which they
  ignored) and none of it was marked as sent. This would have happened whenever the
  donation service started publishing a new kind of event before its consumer had declared
  a queue. Now only that event waits, the log names its kind once a minute, and the rest go
  out as usual. The publisher also used to read "handed back" from a callback that Spring
  AMQP runs on another thread, so a returned event could be marked as sent; each message
  now gets its own answer (correlated publisher confirms), with the return recorded before
  the confirmation completes.
- The gateway and the auth service opened their Redis connection on the first request that
  needed it, with 500 ms to do it. Just after a start this could take longer, and the
  request then went through without its rate limit, its failed-login count or its check
  for a cancelled token. They now connect while they start, before they report ready, and
  allow 2 seconds.
- Lists of campaigns read each campaign's documents with a query of its own: the open
  campaigns on the home page took about 110 queries and up to 1.2 seconds with 100 open
  campaigns. A list now takes two queries. Found by the SlowResponses alert.
- The first upload after the media service started took 2 to 3 seconds longer than the
  next ones: the storage library loaded its link signer on first use. The service now signs
  a throwaway link while it starts (first upload after a restart: 3.1 s before, 1.5 s now).
- The pipeline's scripts were stored without the executable bit (written on Windows), so
  a Linux Jenkins agent would have refused to run them.
- A file picker in the web app lost its purpose from its accessible name once a file was
  chosen (a screen reader heard only "photo.png"); it now says "Choose a picture: photo.png".
- Dates from the services without a time zone are read as UTC, so they no longer show a
  day early or late in the web app.
- The timed jobs of the donation service shared one thread, so asking the payment provider
  about pending donations could hold up the events sent to other services. They now have
  three.
- Signing in within the same second as a password reset gave an access token the gateway
  refused. The moment all of a user's tokens are cancelled is now stored in milliseconds,
  and tokens carry their issue time in milliseconds (`iat_ms`).

### Changed
- The Jenkinsfile no longer assumes AWS or `main`:
  - the analysed and published branch is `MICROLIFT_RELEASE_BRANCH` (default `main`; `v2`
    locally);
  - the registry is `MICROLIFT_IMAGE_REGISTRY`, which replaces `MICROLIFT_ECR_REGISTRY`: ECR
    is still signed in to with the instance role, and any other registry with the
    `image-registry` credentials;
  - the Publish stage keeps the registry sign-in in the build's temporary folder;
  - the SonarQube Maven plugin is pinned (5.9.0.7382).
- `push-image.sh` keeps an image already published for the same commit instead of failing on
  the immutable tag.
- `ci/jenkins/lint.sh` validates with the same Jenkins release and locked plugins as local CI.
- Razorpay's payment notifications (`POST /api/v1/webhooks/**`) have their own limit in the
  gateway, 300 at once refilled at 100 per second per sending address
  (`RATE_LIMIT_WEBHOOK_BURST`, `RATE_LIMIT_WEBHOOK_PER_SECOND`), instead of the visitor limit
  of 40 at once and 20 per second. Razorpay sends from a few addresses, so a busy campaign
  could have its notifications delayed by `429` retries.
- **Breaking:** the public API moved under `/api/v1`: `/api/campaigns/active` is now
  `/api/v1/campaigns/active`, and likewise for `auth`, `admin`, `donations`, `payouts`,
  `media` and `reconciliation`. The old addresses answer `404`. The payment provider's
  webhook was already at `/api/v1/webhooks/razorpay` and is unchanged; calls between
  services stay under `/internal/`. The web app passes on only `/api/v1/...`. Picture and
  document addresses stored before the move are rewritten by database migrations (campaign
  service V3, auth service V5). Entries below this one use the old addresses. See ADR 0015.
- The open and fully funded campaign lists come a page at a time (`page` from 0, `size` up
  to 100, answer `{items, page, size, totalItems, totalPages}`), and the open campaigns are
  ordered by the service, most urgent first, with an optional `category`. The causes page
  shows 12 at a time with Previous and Next. Before, the home page downloaded every
  campaign to show six and to add up the platform's figures. The audit log answers in the
  same shape (its largest page is now 100, was 200). Callers of these endpoints must read
  `items`.
- Health checks moved: the probes use `/livez` and `/readyz` on each service's own port;
  `/actuator/health` and `/actuator/prometheus` are served only on the management port
  (9464). The Helm chart (now 0.2.0) exposes that port and admits it only from the
  namespaces in `metrics.allowFromNamespaces`.
- The README describes version 2. Changes: current stack badges; features as built; the
  calls between services; a schema overview that matches the migrations; the approval
  identity check and the payout flow; the `docker compose` commands; and a roadmap. Links
  to screenshots that never existed, the placeholder author section and the unsupported
  licence claim are gone. CONTRIBUTING lists the checks to run before a pull request.
- Signing in, registering, signing out and changing a password now load the next page in
  full, so no form value typed in one session is kept in pages Next preserves in the
  background.
- Links in confirmation, password-reset and invitation emails point at the web app
  (`WEB_BASE_URL`, default `http://localhost:<WEB_PORT>`).
- `POST /api/campaigns` takes the goal in paise (`goalAmountMinor`) instead of rupees
  (`goalAmount`).
- The web app is served on `WEB_PORT` (default 3000), the port the old app used;
  `WEB_V2_PORT` is gone. Storage accepts uploads from that address by default.
- The gateway allows no browser origin by default (`CORS_ALLOWED_ORIGINS` is empty): browsers
  talk to the web app, which calls the gateway from its server.
- Access tokens last 15 minutes in local use too.
- The web app no longer sends donation emails from the browser (EmailJS); the server sends
  the receipt and the beneficiary's notice once the money is taken.
- `GET /api/media/files/{id}` answers with a redirect to the file instead of the bytes, and
  serves public files only. `POST /api/media/upload` takes an optional `purpose`.
- Files uploaded to the media service before this change are not carried over (they were
  local test data in a Docker volume).
- Approving a payout no longer marks it as paid with an invented reference. It becomes
  `APPROVED`, and `PROCESSED` only when the bank reference is recorded.
- `POST /api/payouts/request` (current web app) needs a `campaignId`; the admin screen now
  asks for the campaign and can mark an approved payout as paid.
- Money is stored as whole paise (`BIGINT` columns named `*_minor`) instead of floating
  point. API responses add `amountMinor`, `goalAmountMinor`, `raisedAmountMinor` and
  `currency`; the rupee fields stay for the current web app.
- A campaign's raised total is now updated from donation events with a single atomic
  `UPDATE`, replacing the call between services.
- The mock payment endpoints (`create-payment-intent`, `verify`) work only with the
  stand-in provider and answer `410 Gone` when Razorpay is in use.
- The donation service refuses to start with `PAYMENT_GATEWAY=razorpay` and a missing key.
- Missing resources return 404 and state conflicts 409 instead of 500 or 403.
- Removed dead code: `DonorController`, `UserService`, the S3 stubs, `/api/campaigns/all`.
- Enum columns are text with CHECK constraints instead of MySQL native enums.
- Backend moved to Spring Boot 4.1.3, Spring Cloud 2025.1.5 and Java 21 for every service,
  with one parent POM and a Maven wrapper.
- Eureka discovery server removed; the gateway uses explicit routes to each service.
- OpenFeign replaced by `RestClient` with connect and read timeouts.
- Local stack runs MySQL 8.4 with one schema and one database user per service.
- One shared backend Dockerfile; containers run as a non-root user and report health.
- Per-service wildcard CORS removed; only the gateway answers cross-origin requests.
- Token filter no longer prints user emails to the log.
- Project moved from `microlift-microservices-crowdfunding-main/` to the repository root.
- `docker-compose.yml` reads secrets from `.env` and waits for MySQL to be healthy.
