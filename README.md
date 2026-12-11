# MicroLift - Crowdfunding Platform for Social Impact

> **Status: version 2, in development, not deployed yet.** These parts work and are tested
> on a local stack: the services, payments in Razorpay test mode, file handling, the new
> web app, the pipeline in Jenkins with SonarQube and Nexus, and monitoring with alerts.
> Deployment to AWS is postponed; see
> [Roadmap](#-roadmap). Decisions are recorded in [docs/adr](docs/adr/) and changes in
> [CHANGELOG.md](CHANGELOG.md). To report a vulnerability, see [SECURITY.md](SECURITY.md).
> Version 1 must not be exposed to the internet.

[![Java](https://img.shields.io/badge/Java-21-red)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-brightgreen)](https://spring.io/projects/spring-boot)
[![Next.js](https://img.shields.io/badge/Next.js-16-black)](https://nextjs.org/)
[![MySQL](https://img.shields.io/badge/MySQL-8.4-orange)](https://www.mysql.com/)
[![Payments](https://img.shields.io/badge/Payments-Razorpay%20test%20mode-blue)](docs/payments.md)

> A crowdfunding platform built as microservices. Donors fund verified Education, Medical
> and Emergency campaigns for beneficiaries.

---

## 📋 Table of Contents

- [Overview](#-overview)
- [Features](#-features)
- [Architecture](#-architecture)
- [Tech Stack](#-tech-stack)
- [Database Schema](#-database-schema)
- [Getting Started](#-getting-started)
- [API Documentation](#-api-documentation)
- [Project Structure](#-project-structure)
- [Workflows](#-workflows)
- [Roadmap](#-roadmap)
- [Contributing](#-contributing)
- [License](#-license)

---

## 🌟 Overview

**MicroLift** connects three kinds of people:
- **Beneficiaries** prove who they are and raise money for education, medical treatment or
  an emergency.
- **Donors** find live campaigns and give through Razorpay's checkout.
- **Administrators** check identity documents, put campaigns live and pay the money out.

### What makes it trustworthy
- **Verified campaigns**: a campaign goes live only after an administrator has accepted the
  beneficiary's identity document and approved the campaign. Both checks are enforced by
  the services, not only by the screens.
- **Every rupee counted once**: amounts are whole paise, never floating point. A paid
  donation reaches the campaign total exactly once, even if the message broker is down at
  the time. A nightly check compares totals, payouts and the payment provider with the
  ledger.
- **Private documents stay private**: identity and supporting documents sit in a separate
  storage bucket. They open only through 5-minute links for the owner or an administrator,
  and every view is recorded.
- **Two people for every payout**: the administrator who requests a payout cannot approve
  it, and a payout can never exceed the money a campaign actually holds.

---

## 🚀 Features

### For beneficiaries
- **Identity check**: upload an ID document privately and follow its review.
- **Campaigns**: start a campaign with a picture and supporting documents (fee letters,
  medical reports). It goes live once an administrator approves it.
- **Campaign dashboard**: progress, donations, money available and payouts for each campaign.
- **Emails** when a donation arrives.

### For donors
- **Browse** live campaigns by category.
- **Donate** through Razorpay's checkout, anonymously if they want.
- **Receipt by email** and a history of their donations.

### For administrators
- **One review queue** for campaigns and identity documents.
- **Payouts** with the two-person rule, finished with the bank's transfer reference.
- **Users**: invite another administrator by email, remove accounts.
- **Reconciliation**: the nightly result, plus a "check now" button.
- **Audit log** of account actions, recording who did what.

### For everyone
- Email confirmation, password reset by emailed link and password change. A reset or a
  change signs out every device.
- Sessions that renew themselves, sign-in lockout after repeated failures, and rate limits.

---

## 🏗️ Architecture

Four services sit behind one gateway. The browser talks only to the web app, which calls
the gateway on the user's behalf.

```mermaid
graph TB
    Browser[Browser]
    Web[Web app - Next.js :3000]
    Gateway[API Gateway :8080]
    Auth[Auth Service :8081]
    Campaign[Campaign Service :8082]
    Donation[Donation Service :8083]
    Media[Media Service :8084]
    Redis[(Redis)]
    Rabbit[(RabbitMQ)]
    MySQL[(MySQL 8.4 - one schema per service)]
    Storage[(S3 / RustFS)]
    Razorpay[Razorpay]
    Mail[Email - Mailpit locally, SES later]

    Browser -->|same origin, session cookies| Web
    Web -->|Bearer token| Gateway
    Gateway --> Auth
    Gateway --> Campaign
    Gateway --> Donation
    Gateway --> Media
    Gateway -->|rate limits, cancelled tokens| Redis
    Donation -->|is the campaign open?| Campaign
    Campaign -->|is the identity accepted?| Auth
    Campaign -->|is this the user's upload?| Media
    Auth -->|is this the user's upload?| Media
    Donation -->|donation events| Rabbit
    Rabbit --> Campaign
    Rabbit --> Auth
    Auth --> Mail
    Auth --> MySQL
    Campaign --> MySQL
    Donation --> MySQL
    Media --> MySQL
    Media --> Storage
    Donation --> Razorpay
```

### Architecture highlights
- **Web app as backend-for-frontend**: tokens stay in `httpOnly` cookies on the web server's
  side; see [ADR 0009](docs/adr/0009-web-app-sessions-and-api-access.md).
- **API Gateway**: checks tokens, rate-limits by client address and routes to each service.
  It never routes the services' internal endpoints.
- **Every service checks the token again** and enforces roles and ownership itself. A call
  one service makes to another for a user passes on that user's token, with explicit
  timeouts.
- **Database per service**: one MySQL schema and user each, changed only by Flyway migrations.
- **Events over RabbitMQ** with a transactional outbox, so a captured donation updates the
  campaign total exactly once.
- Decisions are recorded in [docs/adr](docs/adr/).

---

## 💻 Tech Stack

The full list, with versions and what each tool is used for: [TECH_STACK.md](TECH_STACK.md).

### Backend
| Technology | Purpose |
|-----------|---------|
| **Spring Boot 4.1, Java 21** | Microservices |
| **Spring Cloud Gateway** | API routing, token checks, rate limits |
| **Spring Security (OAuth2 resource server)** | RS256 JWT checks in every service |
| **Spring Data JPA + Flyway** | Database access and versioned migrations |
| **MySQL 8.4** | One schema per service |
| **Redis** | Rate limits, sign-in lockouts, cancelled tokens |
| **RabbitMQ** | Domain events (outbox), dead-letter queues |
| **S3-compatible storage** | Campaign pictures and private documents |
| **Razorpay** | Payments (test mode until launch) |
| **springdoc OpenAPI** | API specifications and Swagger UI |
| **JUnit 5, Mockito, Testcontainers** | Unit and integration tests against real MySQL, RabbitMQ and storage |

### Web app (`web/`)
| Technology | Purpose |
|-----------|---------|
| **Next.js 16 (App Router), React 19** | Pages, server rendering, session routes |
| **TypeScript** | Strict types; API types generated from OpenAPI |
| **Tailwind CSS 4** | Styling with the design's colour and type tokens |
| **React Hook Form + Zod** | Forms and validation |
| **Jest + Testing Library** | Unit tests |
| **Playwright** | Browser journeys against the running stack (`tests/e2e`) |
| **ESLint + Prettier** | Code rules and formatting |

### DevOps and tools
- **Docker** and **Docker Compose**: the local stack. Images run as user 10001 on a
  read-only file system with no Linux capabilities, and carry their own health check.
- **Helm**: one chart for every service (`deploy/helm`), with a values schema, probes,
  NetworkPolicies, PodDisruptionBudgets and autoscaling. See
  [deploy/helm/README.md](deploy/helm/README.md).
- **Jenkins pipeline** (`Jenkinsfile`, scripts in `ci/scripts`): **gitleaks** for secrets,
  **oasdiff** for breaking API changes, **Trivy** for dependencies, Dockerfiles, the chart and
  every image, **kubeconform** for the Kubernetes objects, **SonarQube** quality gates for
  the backend and the web app (with JaCoCo and Jest coverage), and an SBOM (CycloneDX) for
  each image. See [docs/ci/pipeline.md](docs/ci/pipeline.md).
- **Local CI** (`ci/local`): **Jenkins** (controller and an SSH agent), **SonarQube** and
  **Nexus** (Docker registry and Maven repositories) in Docker, set up from code
  (Configuration as Code, locked plugin versions) with one command. See
  [docs/ci/local.md](docs/ci/local.md).
- **Terraform** (`infra/terraform`): the state bucket and the account baseline (audit trail,
  budget emails, image repositories, account-wide security settings), checked with
  `terraform validate` and Trivy. See [infra/terraform/README.md](infra/terraform/README.md).
- **Checkstyle**, **ESLint**: code rules.
- **Monitoring** (`deploy/observability`): **Prometheus** with 15 alert rules (each with a
  runbook and unit tests), **Alertmanager**, **Grafana** dashboards for the services and the
  money path, **Loki** with **Grafana Alloy** for JSON logs, **OpenTelemetry** traces in
  **Jaeger**. See [docs/observability.md](docs/observability.md) and
  [docs/runbooks](docs/runbooks/README.md).
- **Live checks** in Python (`tests/smoke`): about 160 checks against the running stack,
  plus a drill that stops the message broker in the middle of donations.
- **k6** load test (`tests/load`, run by `ci/scripts/load-test.sh`): visitors browsing and
  donors giving at the same time, with limits on response times and errors, and afterwards
  checks that every campaign total matches its donations and that no event was left behind.
  See [tests/load/README.md](tests/load/README.md).
- Planned (see [Roadmap](#-roadmap)): the CI servers on AWS, OWASP Dependency-Check, EKS
  with Argo CD, the load test run nightly against staging.

---

## 🗄️ Database Schema

Each service owns one MySQL schema and its own database user; no service reads another's
tables. The Flyway migrations in each service's `src/main/resources/db/migration` are the
complete, authoritative definition. The services check at start-up that the database
matches them.

| Schema (service) | Tables |
|---|---|
| `microlift_auth` (auth) | `users` (accounts, role, identity-check status), `refresh_tokens` (stored hashed, rotated on use), `user_tokens` (one-time email confirmation and password links), `audit_events`, `sent_notifications` (each email sent once) |
| `microlift_campaign` (campaign) | `campaigns`, `documents`, `campaign_contributions` (every donation event applied once) |
| `microlift_donation` (donation) | `donations` (the ledger), `payment_events` (provider notifications already handled), `outbox_events`, `payouts`, `campaign_fund_locks`, `reconciliation_runs`, `reconciliation_findings` |
| `microlift_media` (media) | `files` (every upload, its owner, purpose and checks), `file_access_log` (every link handed out for a private document) |

Conventions:
- Money is `BIGINT` paise in columns ending `_minor`, with a `currency` column. There is no
  floating point anywhere on the money path.
- Rows in other services are referred to by ID only, with no foreign keys across schemas.
- A change is a new `V<n>__description.sql`; a merged migration is never edited.

---

## 🛠️ Getting Started

### Prerequisites
- **Docker Desktop** (runs the database, the services and the web app)
- **Git**

For working on the code directly you also need **Java 21** and **Node.js 24**.
Maven is not required: use the wrapper, `./mvnw verify` (or `mvnw.cmd verify` on Windows)
from `backend/`.

### Run it locally

#### 1️⃣ Clone the repository
```bash
git clone https://github.com/abhaygarodi/MicroLift.git
cd MicroLift
git checkout v2   # until version 2 replaces main
```

#### 2️⃣ Create your local settings
```bash
cp .env.example .env
```
Open `.env` and fill in every value. The file explains each one. It is ignored by git:
**never commit it**, and never put a real password in a tracked file.

#### 3️⃣ Start everything
```bash
docker compose up --build -d
```
The first build downloads dependencies and takes several minutes. `docker compose ps`
shows every service as `healthy` when the stack is ready.

#### 4️⃣ Open the application
- **Web app**: http://localhost:3000 (`WEB_PORT`)
- **API gateway**: http://localhost:8080
- **API documentation (Swagger UI)**: http://localhost:8080/swagger-ui.html
- **Emails the app sends** (confirmation and password-reset links): http://localhost:8025.
  They are caught locally; nothing is sent to a real address.
- **Message broker (RabbitMQ) screen**: http://localhost:15672, user `microlift`, password
  from `RABBITMQ_PASSWORD` in `.env`.
- **File storage** (S3 protocol, RustFS): http://localhost:9000. Browsers are sent there by
  signed links; there is nothing to open by hand.
- **Monitoring**: dashboards, logs and traces in Grafana at http://localhost:3001 (user
  `admin`), Prometheus at http://localhost:9090, Alertmanager at http://localhost:9093,
  Jaeger at http://localhost:16686. Alerts are emailed to Mailpit. See
  [docs/observability.md](docs/observability.md).

Payments run against a stand-in provider by default (`PAYMENT_GATEWAY=fake`): the whole
donation flow works and no money moves. To use Razorpay's test or live keys see
[docs/payments.md](docs/payments.md).

If port 3000, 8080, 3306 or 9000 is already in use, set `WEB_PORT`, `GATEWAY_PORT`,
`MYSQL_HOST_PORT` or `STORAGE_PORT` in `.env`. Every port except the web app's and the
gateway's is open to this computer only (`127.0.0.1`).

#### Everyday commands
```bash
docker compose ps                      # what is running and whether it is healthy
docker compose logs -f campaign-service
docker compose up --build -d web       # rebuild and restart one service
docker compose stop                    # stop everything, keep the data
docker compose down -v                 # remove everything, data included
```
The whole stack runs in Docker Desktop with 8 GB of memory. Building every image at once
while the stack runs can exhaust that: build one image at a time
(`docker compose build auth-service`, and so on).

### First administrator
Administrator accounts cannot be created through the registration page. Set
`MICROLIFT_BOOTSTRAP_ADMIN_EMAIL` and `MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD` in `.env`
before the first start; the auth service creates that account once. Afterwards clear both
values. An existing account is never changed. Further administrators are invited from the
users page.

### Working on the backend
All commands run from `backend/` and need only Java 21 (Maven comes from the wrapper).
Docker must be running for the integration tests, which start MySQL 8.4, RabbitMQ and
RustFS (file storage) in containers.

| Command | What it does |
|---|---|
| `./mvnw verify` | Code rules (Checkstyle), unit tests, integration tests and the test coverage minimum for every module |
| `./mvnw verify -DskipITs` | The same without the integration tests (no Docker needed); coverage is reported but its minimum is not checked |
| `./mvnw -pl auth-service -am verify` | One service and what it depends on |
| `./mvnw validate` | Code rules only |

On Windows use `mvnw.cmd` in place of `./mvnw`.

- Shared behaviour (error format, security, outbox, test support) lives in
  `backend/microlift-common`.
- API specifications are in [docs/api](docs/api/).
- Who may call each endpoint is in [docs/security/access-rules.md](docs/security/access-rules.md).
- How a donation becomes money held for a campaign is in [docs/payments.md](docs/payments.md).
- How files are uploaded, stored and opened is in [docs/files.md](docs/files.md).
- To prove the running stack works as a whole, run the live checks in
  [tests/smoke](tests/smoke/): `python tests/smoke/live_check.py` (with
  `PAYMENT_GATEWAY=fake`).

### Working on the web app
```bash
docker compose stop web   # the development server takes the stack's web address
cd web
npm ci
npm run dev               # http://localhost:3000, calls the gateway at http://localhost:8080
npm run verify            # type check, ESLint, Prettier and Jest
```
Needs Node.js 24. See [web/README.md](web/README.md).

### Browser journeys
The journeys people take through the web app are tested in Chromium with Playwright
against the running stack: donor registration to donation, beneficiary identity check to a
campaign an administrator puts live, two-administrator payouts, password reset, and who
may see what.
```bash
cd tests/e2e
npm ci
npx playwright install chromium   # once per machine
npm test
```
Paying journeys need `PAYMENT_GATEWAY=fake`; with Razorpay the donor journey stops once
Razorpay's checkout has opened and the payout journey is skipped. Every journey fails if the
site's Content Security Policy blocks anything. Never run it against production: it creates accounts and data. See
[tests/e2e/README.md](tests/e2e/README.md).

### The pipeline on your machine
Jenkins, SonarQube and Nexus run in Docker next to the code and run the whole pipeline on a
branch. They need the memory the app stack uses, so stop the app first:
```bash
docker compose stop
ci/local/up.sh          # Jenkins http://localhost:8180, SonarQube :9100, Nexus :8181
ci/local/build.sh       # the pipeline on the branch checked out (commit first)
ci/local/down.sh        # stop CI; then docker compose start for the app
```
The passwords are in `ci/local/.env` (git-ignored). See [docs/ci/local.md](docs/ci/local.md).

---

## 📡 API Documentation

Every service publishes an OpenAPI 3 specification. Browse them all in Swagger UI at
http://localhost:8080/swagger-ui.html; the committed copies are in [docs/api](docs/api/), and
who may call what is in [docs/security/access-rules.md](docs/security/access-rules.md).

Base address: `http://localhost:8080/api` (the gateway). Browsers do not call it: the web app
calls it from its server with the user's token. Amounts are always whole paise
(`amountMinor`, `goalAmountMinor`; 100 paise = 1 rupee). Errors use the problem-details
format (RFC 9457).

### Accounts

#### Register (donor or beneficiary)
```http
POST /auth/register
Content-Type: application/json

{
  "fullName": "Anita Rao",
  "email": "anita@example.com",
  "password": "a long passphrase",
  "role": "BENEFICIARY"
}
```
Administrators cannot register; see [First administrator](#first-administrator).

#### Sign in
```http
POST /auth/login
Content-Type: application/json

{ "email": "anita@example.com", "password": "a long passphrase" }
```
The answer holds a 15-minute access token (`token`, send it as `Authorization: Bearer`),
a one-time `refreshToken` for `POST /auth/refresh`, and the user's role and KYC status.

### Campaigns

#### Start a campaign (beneficiary)
```http
POST /campaigns
Authorization: Bearer <token>
Content-Type: application/json

{
  "beneficiaryId": 12,
  "title": "Books and fees for class 10",
  "description": "What the money is for ...",
  "category": "EDUCATION",
  "goalAmountMinor": 5000000,
  "endDate": "2027-03-31",
  "location": "Pune",
  "imageUrl": "<url of a finished CAMPAIGN_IMAGE upload>",
  "documentUrls": ["<url of a finished CAMPAIGN_DOCUMENT upload>"]
}
```
Files are uploaded first in three steps (`POST /media/uploads`, `PUT` to storage,
`POST /media/uploads/{id}/complete`); see [docs/files.md](docs/files.md). The campaign
starts as `PENDING`.

#### Public campaigns
```http
GET /campaigns/active
GET /campaigns/{id}
```

#### Approve, reject or take down (administrators)
```http
POST /campaigns/{id}/verify?status=ACTIVE
Authorization: Bearer <administrator token>
```
`409` until the beneficiary's identity document has been accepted
(`POST /auth/verify-user/{id}?status=VERIFIED`). `REJECTED` takes a campaign down. A
campaign that has received money cannot be deleted, only taken down.

### Donations

Amounts are in paise. The full flow, the webhook and the states are described in
[docs/payments.md](docs/payments.md). Every night the service checks that campaign totals,
payouts and the payment provider agree with its ledger; administrators read the result at
`GET /reconciliation/runs` and can start a check with `POST /reconciliation/runs`.

#### Start a donation
```http
POST /donations/orders
Authorization: Bearer <token>
Idempotency-Key: 7f1c0a52-6f0e-4c61-9d57-3f1f4a1e0b11
Content-Type: application/json

{
  "campaignId": 1,
  "amountMinor": 50000,
  "anonymous": false
}
```
The answer holds the provider's `orderId` and public `keyId` for the checkout.

#### Confirm a donation
```http
POST /donations/confirm
Authorization: Bearer <token>
Content-Type: application/json

{
  "orderId": "order_Qx...",
  "paymentId": "pay_Qx...",
  "signature": "<what the checkout returned>"
}
```
`200` with the captured donation, or `402` if the money was not taken.

---

## 📁 Project Structure

```
microlift/
├── backend/                      # Maven multi-module build (Java 21)
│   ├── microlift-common/         # Shared: error format, security, outbox, test support
│   ├── api-gateway/              # Spring Cloud Gateway (:8080)
│   ├── auth-service/             # Accounts, tokens, identity checks, emails (:8081)
│   ├── campaign-service/         # Campaigns, documents, raised totals (:8082)
│   ├── donation-service/         # Donations, payments, payouts, reconciliation (:8083)
│   └── media-service/            # File uploads and private documents (:8084)
├── web/                          # Web app (Next.js, TypeScript)
├── deploy/docker/                # Files used by the local stack
├── deploy/helm/                  # One Helm chart for every service, values per service
├── deploy/observability/         # Prometheus, alert rules, Alertmanager, Loki, Alloy, Jaeger, Grafana
├── ci/scripts/                   # The pipeline's checks, also run by hand
├── ci/jenkins/                   # Jenkins: controller and agent images, plugins, Configuration as Code
├── ci/local/                     # Jenkins, SonarQube and Nexus on this machine
├── infra/terraform/              # AWS: state bucket, account baseline, later the environments
├── docs/                         # ADRs, API specs, pipeline, security, payments, files, monitoring
├── docs/runbooks/                # What to do when each alert fires
├── tests/e2e/                    # Browser journeys (Playwright)
├── tests/smoke/                  # Live checks and the broker outage drill
├── tests/load/                   # Load test (k6)
├── .github/                      # Code owners, pull request and issue templates
├── compose.yaml                  # Local stack
├── Jenkinsfile                   # The pipeline
├── .env.example                  # Every setting, explained
├── CHANGELOG.md  CONTRIBUTING.md  SECURITY.md
```

---

## 🔄 Workflows

### 1. Registration and email confirmation

```mermaid
sequenceDiagram
    participant U as Person
    participant W as Web app
    participant A as Auth Service
    participant M as Mail (Mailpit locally)

    U->>W: Register as donor or beneficiary
    W->>A: POST /auth/register (through the gateway)
    A->>A: Hash the password, create the account
    A->>M: "Confirm your email address" with a one-time link
    A-->>W: Account and tokens
    W-->>U: Signed in (tokens kept in httpOnly cookies)
    U->>W: Opens the link, presses "Confirm my email"
    W->>A: POST /auth/verify-email
    A-->>W: Email confirmed
```

### 2. Campaign creation and approval

```mermaid
sequenceDiagram
    participant B as Beneficiary
    participant W as Web app
    participant MS as Media Service
    participant S as Storage
    participant C as Campaign Service
    participant AU as Auth Service
    participant A as Administrator

    B->>W: Fill in the campaign, choose a picture and documents
    W->>MS: POST /media/uploads (one per file)
    MS-->>W: Signed upload link
    W->>S: PUT the file
    W->>MS: POST /media/uploads/{id}/complete (type and size checked)
    W->>C: POST /campaigns with the file addresses
    C->>MS: Are these finished uploads of this beneficiary?
    C->>C: Save the campaign as PENDING
    A->>W: Open the verification queue (/admin)
    W->>C: POST /campaigns/{id}/verify?status=ACTIVE
    C->>AU: Is the beneficiary's identity accepted? (administrator's token)
    AU-->>C: VERIFIED
    C-->>W: The campaign is live (409 if the identity is not accepted yet)
```

### 3. Donation

```mermaid
sequenceDiagram
    participant D as Donor
    participant F as Web app
    participant DS as Donation Service
    participant R as Razorpay
    participant MQ as RabbitMQ
    participant CS as Campaign Service

    D->>F: Choose campaign and amount
    F->>DS: POST /donations/orders
    DS->>CS: Is the campaign open?
    DS->>R: Create order
    DS-->>F: orderId, amount, keyId (donation PENDING)
    D->>R: Pay on Razorpay's checkout
    R-->>F: orderId, paymentId, signature
    F->>DS: POST /donations/confirm
    DS->>R: Fetch the payment
    DS->>DS: CAPTURED + outbox row, one transaction
    DS-->>F: Donation captured
    R->>DS: Webhook payment.captured (signed, repeats ignored)
    DS->>MQ: donation.captured
    MQ->>CS: Deliver
    CS->>CS: raised = raised + amount, once per donation
```

### 4. Identity check (KYC)

```mermaid
flowchart TD
    A[Beneficiary sends an ID document] --> B["Stored in the private bucket; status PENDING"]
    B --> C["Administrator opens it through a 5-minute link; the view is recorded"]
    C --> D{Decision}
    D -->|Accept identity| E[VERIFIED]
    D -->|Not accepted| F[REJECTED: the beneficiary can send a new document]
    E --> G[Their campaigns can be approved]
```

### 5. Payout

```mermaid
flowchart TD
    A[Administrator 1 requests a payout for a campaign] --> B{Within the money the campaign holds?}
    B -->|No| X[Refused]
    B -->|Yes| C[PENDING]
    C --> D["Administrator 2 approves; the requester cannot"]
    D --> E[Bank transfer made outside MicroLift]
    E --> F[Marked PROCESSED with the bank's reference]
```

---

## 🗺️ Roadmap

Version 2 is built in phases; each ends with its checks passing and a written report.

| Phase | What | Status |
|---|---|---|
| 0 | Clean start: new branch, backdoors and committed secrets removed | Done; history clean-up and key rotation are waiting on the owner |
| 1 | Backend foundation: Spring Boot 4.1, Flyway, validation, error format, tests | Done |
| 2 | CI: Jenkins, SonarQube, Nexus | Running on this machine (`ci/local`); the servers on AWS wait for the account |
| 3 | Identity and access: tokens, sessions, email flows, rate limits, audit | Done |
| 4 | Money path: Razorpay, ledger, outbox, payouts, reconciliation | Done in test mode; webhook needs a public address, settlement comparison to come |
| 5 | Files and identity documents on object storage | Done |
| 6 | New web app (Next.js) and browser tests | Done |
| 7 | Containers and full pipeline: Helm chart, Trivy, SBOM, image registry | Done on this machine, in Jenkins; publishing to Nexus waits for its licence to be accepted, pushing to ECR for the AWS account |
| 8 | AWS with Terraform, EKS, Argo CD | Started: the state bucket and account baseline are written and checked, waiting to be applied to the account |
| 9 | Monitoring, logs, tracing, alerts | Done on this machine (alerts by email, fault drills passed); Slack, CloudWatch and the cluster setup come with Phase 8 |
| 10 | Production launch: load test, restore drill, security review, live keys | Planned |

Product ideas not yet planned: updates from beneficiaries on their campaigns, sharing to
social media, and Hindi and other Indian languages.

---

## 🤝 Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md): short-lived branches, Conventional Commits, pull
requests with a "how it was verified" section, and an ADR for every real design choice.
Before opening a pull request run `./mvnw verify` in `backend/` and `npm run verify` in
`web/`.

---

## 📝 License

The repository has no licence file yet. The version 1 README named the MIT License; the
owner will confirm the licence and add a `LICENSE` file before the first release.

---

## 🙏 Credits

Version 1 of MicroLift was created by [abhaygarodi](https://github.com/abhaygarodi).
Version 2 rebuilds it for production on the same features and workflow.

<div align="center">

[⬆ Back to Top](#microlift---crowdfunding-platform-for-social-impact)

</div>
