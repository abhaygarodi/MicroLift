# What MicroLift is built with

MicroLift is a crowdfunding platform: beneficiaries raise money for medical bills and
student fees, donors give through Razorpay, and administrators check identities, campaigns
and payouts. This page lists every tool and library the project uses, which version, and
what it is used for.

Everything below runs on one computer with Docker. Deployment to AWS is written but not
switched on yet (see [What is not done yet](#what-is-not-done-yet)).

## How the parts fit together

```
Browser
  └── Web app (Next.js)              signs users in with secure cookies, shows every screen
        └── API gateway              checks tokens, limits request rates, routes /api/v1/...
              ├── auth-service       accounts, sign-in, email links, identity checks (KYC)
              ├── campaign-service   campaigns, documents, approvals, totals raised
              ├── donation-service   Razorpay payments, donations, refunds, payouts, nightly money check
              └── media-service      uploads and downloads of pictures and documents

Each service has its own MySQL database. Redis holds rate limits and signed-out tokens.
RabbitMQ carries events between services (a donation updates the campaign's total).
Uploaded files are kept in S3-compatible object storage.
```

## Website

| Tool | Version | Used for |
|---|---|---|
| Next.js | 16.5.0 | The web app: pages, server-side rendering, and a small server that holds the sign-in cookies |
| React | 19.3.1 | Building the screens |
| TypeScript | 5.9.3 | Type-checked code (strict mode) |
| Tailwind CSS | 4.3.3 | Styling |
| React Hook Form | 7.93.0 | Forms |
| Zod | 4.6.7 | Checking form input and API answers |
| openapi-typescript and openapi-fetch | 7.13.0, 0.17.0 | API types generated from the services' OpenAPI specifications |
| Razorpay Checkout | hosted by Razorpay | Card and UPI payments; card details never reach MicroLift |
| ESLint and Prettier | 10, 3.10.2 | Code rules and formatting |
| Node.js | 24 | Running and building the web app |

## Backend

Five services in Java, plus one shared library (`microlift-common`).

| Tool | Version | Used for |
|---|---|---|
| Java | 21 | Language and runtime |
| Spring Boot | 4.1.3 | Every service: web, security, data access, validation, health checks |
| Spring Cloud Gateway | Spring Cloud 2025.1.5 | The API gateway: routing, token checks, rate limits, timeouts |
| Spring Security (OAuth2 resource server) | with Spring Boot | Checking signed tokens and roles in every service |
| Spring Data JPA and Hibernate | with Spring Boot | Database access |
| Flyway | with Spring Boot | Database schema changes, one numbered script at a time |
| springdoc-openapi | 3.2.1 | OpenAPI specifications and Swagger UI |
| AWS SDK for Java | 2.60.0 | Talking to S3-compatible object storage |
| Maven (wrapper) | 3.9.16 | Building and testing |
| Checkstyle | 14.4.0 | Code rules (Google style) |
| JaCoCo | 0.8.16 | Test coverage, with a minimum each module must keep |

## Data and messaging

| Tool | Version | Used for |
|---|---|---|
| MySQL | 8.4 LTS | One database and one database user per service |
| Redis | 7 | Rate limits, sign-in lockout, tokens cancelled at sign-out |
| RabbitMQ | 4 | Events between services, with a dead-letter queue for each consumer |
| RustFS | 1.0.7 | S3-compatible object storage on this computer (Amazon S3 on AWS) |

Money is stored in paise as whole numbers, never as decimals. A donation and the event
that announces it are saved in one transaction (the "outbox" pattern), so a captured
donation always reaches the campaign's total, even when RabbitMQ is down for a while.

## Payments and email

| Tool | Used for |
|---|---|
| Razorpay (test mode) | Orders, checkout, signed payment notifications (webhooks), refunds, and the list of payments the nightly money check compares with |
| Mailpit | Catches every email on this computer so it can be read at http://localhost:8025 (Amazon SES is planned for AWS) |

## Security

| What | How |
|---|---|
| Sign-in | RS256-signed access tokens (15 minutes) and rotating refresh tokens; signing out cancels the token at once |
| In the browser | Tokens only in `httpOnly` cookies, never in page storage; a Content Security Policy for every page |
| Access rules | Checked in the gateway and again in every service (roles, and who owns what) |
| Abuse | Rate limits per address, sign-in lockout, a separate limit for Razorpay's notifications |
| Files | Private documents only through links that expire after 5 minutes; every view is logged |
| Secrets | None in git; `gitleaks` checks every commit |

## Monitoring

| Tool | Version | Used for |
|---|---|---|
| Prometheus | 3.16.0 | Collecting metrics from every service |
| Alertmanager | 0.35.1 | Sending alerts (by email locally; Slack is planned) |
| Grafana | 13.4.0 | Dashboards, at http://localhost:3001 |
| Loki | 3.7.11 | Storing logs |
| Grafana Alloy | 1.22.0 | Collecting the containers' logs for Loki |
| Jaeger | 2.23.0 | Following one request through every service (tracing) |
| OpenTelemetry | with Spring Boot | Sending traces from the services to Jaeger |

There are 15 alert rules, each with a test, and a step-by-step guide (runbook) for each
alert in [docs/runbooks](docs/runbooks).

## Testing

| Tool | Version | Used for | Number of tests |
|---|---|---|---|
| JUnit 5 and Mockito | with Spring Boot | Unit tests of the services | 314 backend tests in all, unit and integration |
| Testcontainers | with Spring Boot | Integration tests against real MySQL, RabbitMQ, Redis and object storage in Docker | (included above) |
| Jest and Testing Library | 30.5.2, 16.3.3 | Unit tests of the web app | 120 |
| Playwright | 1.65.2 | Browser journeys: donor, beneficiary, admin, payouts, password reset | 9 |
| Python live checks | Python 3 | Calls against the running app: every role, every rule | 166 |
| k6 | 2.4.0 | Load test: visitors and donors at the same time, then checks that every total adds up | |

## Build, CI and code quality

The [Jenkinsfile](Jenkinsfile) runs 11 stages. Every tool runs from a Docker image pinned
to an exact version, so a laptop and Jenkins run exactly the same checks.

| Tool | Version | Used for |
|---|---|---|
| Jenkins | 2.580.3 LTS | Runs the pipeline; set up entirely from files (Configuration as Code, locked plugin versions) |
| SonarQube Community Build | 26.12 | Code quality and coverage for the backend and the web app; the build stops if a quality gate fails |
| Nexus Repository | 3.98.5 | Docker registry and Maven repository for what the pipeline builds |
| Trivy | 0.77.0 | Scans dependencies, Docker images, Dockerfiles, the Helm chart and Terraform for known vulnerabilities and mistakes |
| gitleaks | 8.30.1 | Finds secrets in commits |
| oasdiff | 1.42.0 | Stops a change that would break the API for existing callers |
| ORAS | 1.3.0 | Attaches each image's list of contents (SBOM, CycloneDX) to the image in the registry |
| Docker and Docker Compose | 29 | Every service and tool runs in a container; one command starts the whole stack |

Pipeline stages, in order: secret scan, backend build and tests, web app build and tests,
API compatibility, dependency scan, Helm chart and Dockerfile checks, Terraform checks,
monitoring configuration checks, Docker images with scans, SonarQube quality gates, and
publishing. See [docs/ci/pipeline.md](docs/ci/pipeline.md) and, for running it on your own
computer, [docs/ci/local.md](docs/ci/local.md).

## Deployment

| Tool | Version | Used for | State |
|---|---|---|---|
| Helm | 4.3.2 | One chart for every service ([deploy/helm](deploy/helm)), with network rules and non-root containers | Tested in a local Kubernetes cluster (k3s) |
| kubeconform | 0.7.0 | Checking the chart's Kubernetes objects | Runs in the pipeline |
| Terraform | 1.17.3 | AWS setup in Mumbai (`ap-south-1`): state storage, account settings, image registries | Written and checked, not applied |
| Argo CD | | Deploying from a GitOps repository | Planned with AWS |

## Project standards

- Conventional Commits, a [CHANGELOG](CHANGELOG.md) and Semantic Versioning.
- Architecture decisions recorded in [docs/adr](docs/adr) (16 so far).
- API under `/api/v1`, errors in one format (RFC 9457 problem details).
- Settings only from the environment; the same image runs everywhere.

## What is not done yet

- **AWS:** servers, Kubernetes (EKS), the staging site, Argo CD, CloudWatch and the
  domain name. The code for the first part is written; switching it on is postponed.
- **Real payments:** Razorpay live keys need a public address for payment notifications,
  so the app runs in Razorpay's test mode, where no money moves.
- **Slack alerts:** alerts go to email until a Slack workspace is chosen.
- **Publishing to Nexus:** written and tested against a registry, waiting for Nexus'
  licence to be accepted.
- **Legal pages:** the terms, privacy and refund pages are drafts with parts still to fill in.
