# Contributing

## Branches

- `main` is protected: changes arrive by pull request with a review and a green pipeline.
- Work on short-lived branches named `feature/<topic>`, `fix/<topic>` or `chore/<topic>`.
- `v2` is the integration branch for the enterprise rebuild until it replaces `main`.

## Commits

Use [Conventional Commits](https://www.conventionalcommits.org/):

```
<type>(<optional scope>): <summary in the imperative, under 72 characters>
```

Types: `feat`, `fix`, `docs`, `refactor`, `test`, `build`, `ci`, `chore`, `perf`, `revert`.
Scopes are service or area names: `auth`, `campaign`, `donation`, `media`, `gateway`, `web`, `deploy`, `ci`, `infra`.

## Pull requests

- Keep them small enough to review in one sitting.
- Fill in the template, especially **How it was verified**.
- A change is done when it runs, its tests pass in CI, quality gates are green and its docs are updated.

## Before you open a pull request

| Change touches | Run | Needs |
|---|---|---|
| `backend/` | `./mvnw verify` in `backend/` (Checkstyle, unit and integration tests, coverage minimum) | Java 21, Docker |
| `web/` | `npm run verify` in `web/` (types, ESLint, Prettier, Jest) | Node.js 24 |
| an API | re-export the specs and run `npm run api:types` in `web/` (see [docs/api](docs/api/README.md)) | the running stack |
| a user journey | `npm test` in `tests/e2e/` | the running stack with `PAYMENT_GATEWAY=fake` |
| anything across services | `python tests/smoke/live_check.py` | the running stack with `PAYMENT_GATEWAY=fake` |
| campaign lists, donations, or anything else on a busy path | `ci/scripts/load-test.sh`, and compare with the last run (see [tests/load](tests/load/README.md)) | the running stack with `PAYMENT_GATEWAY=fake` |
| a Dockerfile, `deploy/helm/` or `compose.yaml` | `ci/scripts/check-chart.sh`, then `build-image.sh` and `scan-image.sh` for the image (see [docs/ci/pipeline.md](docs/ci/pipeline.md)) | bash, Docker |
| dependencies | `ci/scripts/scan-dependencies.sh` | bash, Docker |
| the `Jenkinsfile` | `ci/jenkins/lint.sh`, then the whole pipeline: `ci/local/build.sh` | bash, Docker |
| `ci/jenkins/` or `ci/local/` (Jenkins, its plugins, the agent, SonarQube, Nexus) | `ci/local/up.sh`, then `ci/local/build.sh` (see [docs/ci/local.md](docs/ci/local.md)) | bash, Docker |
| `infra/terraform/` | `ci/scripts/check-terraform.sh`, then `infra/terraform/tf.sh <module> plan` if you can sign in to the account (see [infra/terraform/README.md](infra/terraform/README.md)) | bash, Docker |
| `deploy/observability/` (alert rules, dashboards, monitoring configuration) | `ci/scripts/check-observability.sh`. A changed alert needs its test in `prometheus/tests` and its runbook in `docs/runbooks` (see [docs/observability.md](docs/observability.md)) | bash, Docker |

Write in the pull request what you ran and what it showed. The pipeline runs the same checks
and a secret scan of your commits (`ci/scripts/scan-secrets.sh`).

Until Jenkins runs on a server, it runs on your machine ([docs/ci/local.md](docs/ci/local.md)):
commit, then `ci/local/build.sh` runs the whole pipeline on your branch, including the
SonarQube quality gate on the release branch. Builds do not start by themselves, so run it
before asking for a merge and put its result in the pull request.

A new script that the pipeline runs must be executable in git. On Windows, which does not
record that, run `git update-index --chmod=+x <script>` after adding it.

## Versions

Releases follow [Semantic Versioning](https://semver.org/) and are recorded in `CHANGELOG.md`.

## Decisions

Design decisions are recorded as short documents in `docs/adr/`. Add one when you choose
between real alternatives; supersede an old one rather than editing it.

## Never commit

Secrets, `.env` files, uploaded user files, build output, IDE metadata, or logs.
