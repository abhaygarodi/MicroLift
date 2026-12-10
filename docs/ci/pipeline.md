# The pipeline

The [`Jenkinsfile`](../../Jenkinsfile) checks every branch and pull request, and analyses and
publishes the release branch (`MICROLIFT_RELEASE_BRANCH`: `main`, or `v2` in local CI). It
runs in Jenkins on this machine today: see [local.md](local.md). Each stage runs the
project's own build commands or a script in
[`ci/scripts`](../../ci/scripts), so every check can be repeated on a developer's machine.
The scripts need only bash and Docker (Git Bash works on Windows): every tool runs from a
Docker image pinned by digest in [`ci/scripts/tools.sh`](../../ci/scripts/tools.sh), so Jenkins
and a laptop use exactly the same versions. Why it is built this way:
[ADR 0008](../adr/0008-delivery-pipeline-and-gitops.md) and
[ADR 0012](../adr/0012-container-images-and-helm-chart.md).

## Stages

| # | Stage | Runs | Fails the build on |
|---|---|---|---|
| 1 | Secrets | `ci/scripts/scan-secrets.sh <commits>` (gitleaks) | Any secret in the commits being checked |
| 2 | Backend | `./mvnw verify` in `backend/` | A Checkstyle violation, a failing unit or integration test, or test coverage under a module's minimum (90% of lines and 70% of branches; 60% and 65% for `microlift-common`) |
| 3 | Web | `npm ci`, `npm run check:install`, `npm run verify`, `npm run build` in `web/` | A package for this system that npm skipped (it does so without an error when a download fails); a type error, an ESLint or Prettier finding, a failing Jest test, a failed build |
| 4 | API compatibility | `ci/scripts/check-api.sh <base>` (oasdiff) | A breaking change to an API specification in `docs/api` |
| 5 | Dependencies | `ci/scripts/scan-dependencies.sh` (Trivy) | A HIGH or CRITICAL vulnerability with a fix in a declared dependency (npm lock files, Maven POMs) |
| 6 | Chart and Dockerfiles | `ci/scripts/check-chart.sh` (Helm, kubeconform, Trivy) | A lint or Kubernetes schema error; a HIGH or CRITICAL misconfiguration |
| 7 | Terraform | `ci/scripts/check-terraform.sh` (Terraform, Trivy) | Unformatted code; a module that does not set up from its lock file or is invalid; a HIGH or CRITICAL misconfiguration |
| 8 | Monitoring | `ci/scripts/check-observability.sh` (promtool, amtool, Loki, Alloy, Jaeger, jq) | An invalid configuration for any monitoring component; a failing alert rule test; a dashboard that is not valid JSON, uses a data source that is not provisioned, or has a query that is not valid PromQL |
| 9 | Images | `ci/scripts/build-image.sh` and `scan-image.sh` for each service (Trivy) | A HIGH or CRITICAL vulnerability with a fix; a HIGH or CRITICAL secret in an image |
| | *Pull requests and other branches stop here.* | | |
| 10 | SonarQube | Maven's SonarQube analysis of the backend (with JaCoCo coverage), then its quality gate; `ci/scripts/sonar-web.sh` for the web app (with Jest coverage), then its quality gate | A failed quality gate in either project |
| 11 | Publish | `ci/scripts/push-image.sh` for each service; the parent POM and `microlift-common` to the Maven repository (`mvnw deploy`). Skipped while Jenkins' `MICROLIFT_PUBLISH` is `false`, as in local CI until Nexus' licence is accepted | A push, SBOM upload or package upload that fails |

Stage 8 runs each monitoring tool in the version [compose.yaml](../../compose.yaml) runs, read from
that file, so the check and the stack cannot drift apart.

Which commits stage 1 reads: a pull request's own commits; on a branch, those since the last
build that passed; on a branch's first build, the whole history. Stage 4 compares with the
pull request's target branch, or on a branch with the last commit that passed.

Kept with each build: the test reports, the rendered Kubernetes objects
(`build/ci/chart/`), and for each image the full Trivy report and its SBOM
(`build/ci/images/<service>.trivy.json`, `<service>.cdx.json`), and after publishing the
image digests.

## Images

- Tagged `microlift/<service>:<commit>` with the full commit id, and labelled with it
  (`org.opencontainers.image.revision`). No image is ever tagged `latest`.
- Built with `--pull`, and every image installs the operating system's security fixes when it
  is built, so a fix released after the base image is not missed.
- Scanned before they are pushed. Published to the registry (Amazon ECR; Nexus in local CI)
  as `<registry>/microlift/<service>:<commit>`, with the SBOM attached to the image in the
  registry (an OCI referrer, `application/vnd.cyclonedx+json`), so the registry can tell
  which packages each image carries. `oras discover <image>` lists it.

## Running the checks on your machine

From the repository root, with Docker running:

```bash
ci/scripts/scan-secrets.sh                 # commits not on origin/main; "--all" for everything
ci/scripts/check-api.sh                    # against origin/main
ci/scripts/scan-dependencies.sh            # after a Maven build, so ~/.m2 has the POMs
ci/scripts/check-chart.sh
ci/scripts/check-terraform.sh              # no AWS account needed
ci/scripts/check-observability.sh
ci/scripts/build-image.sh auth-service local
ci/scripts/scan-image.sh auth-service local
ci/jenkins/lint.sh                         # the Jenkinsfile, in a throwaway Jenkins (about 3 minutes)
SONAR_HOST_URL=... SONAR_TOKEN=... ci/scripts/sonar-web.sh   # the web app to a SonarQube
ci/local/build.sh                          # the whole pipeline in local Jenkins (docs/ci/local.md)
ci/scripts/load-test.sh                    # k6 against the running stack (PAYMENT_GATEWAY=fake)
```

The load test is not a pipeline stage yet: it needs a running environment. It joins the
nightly jobs once staging exists (Phase 8); see [tests/load](../../tests/load/README.md).

The first Trivy run downloads its vulnerability database (about 1 minute); it is kept in the
Docker volume `microlift-trivy-cache`. Reports go to `build/ci/` (git-ignored).

On Windows the scans read the repository through Docker Desktop's file sharing, which is
slower than on Linux. The scripts copy out only the files a scan needs for that reason.

## Accepted findings

The usual answer to a finding is to update the package or the base image. When a finding has
been checked and does not apply, it is recorded, with the reason, in:

- [`.gitleaksignore`](../../.gitleaksignore): secrets, by exact fingerprint (commit, file,
  rule, line), so the same text anywhere else is still reported.
- [`.trivyignore.yaml`](../../.trivyignore.yaml): vulnerabilities and misconfigurations, each
  with an end date after which the scan fails again.

## Status

| | Status |
|---|---|
| Scripts for stages 1 and 4 to 9, and publishing | Run on this machine with Docker; each gate also shown to fail on a planted problem (see below). Publishing was run against a local OCI registry: the SBOM was attached to the pushed digest and read back unchanged |
| The chart in a cluster | `deploy/helm/local-cluster/up.sh` (k3s, restricted Pod Security): live checks 156/156 and browser tests 9/9 against it; see [deploy/helm/README.md](../../deploy/helm/README.md) |
| Stages 2 and 3 | The project's own build commands, run locally at every change |
| The Jenkinsfile's syntax | Validated by Jenkins 2.580.3's own validator with the plugins in [`ci/jenkins/plugins.txt`](../../ci/jenkins/plugins.txt) (`ci/jenkins/lint.sh`); a copy with a misspelt option and condition is refused |
| The whole pipeline in Jenkins | Run in local CI ([local.md](local.md)) on `v2`, 2026-12-10, build 6: every stage passed (314 backend tests, 120 web tests, every coverage minimum met, six images built and scanned); Publish skipped, as Nexus' licence is not accepted. Builds 3 to 5 found the problems fixed that day (npm skipping a package, a quality gate waited for twice, Terraform files the next build could not delete) |
| SonarQube | Both projects analysed with coverage in build 6, each quality gate waited for on its own analysis, both passed. Backend coverage 88.1%, web 15.6% (pages are covered by the browser tests, which SonarQube does not see). The default gate judges new code only, so the first analyses had nothing to judge. Of 13 bugs and vulnerabilities reported, one was fixed (a `SecureRandom` made per call) and 12 are marked as false positives in SonarQube, each with its reason |
| Publishing to Nexus (images with SBOMs, Maven packages) | Not run: Nexus refuses uploads until its licence is accepted. `push-image.sh` was checked against a local registry (a new image, the same tag again, an image without its SBOM, a registry that does not answer) |
| The ECR sign-in | Waits for the AWS account |
| Deploying to staging, browser and load tests there, promotion to production, Slack | Phase 8 and 9; written then, with the GitOps repository |

Results on 2026-12-08, all six images built from the same commit:

| Check | Result |
|---|---|
| Secrets in the 39 commits of `v2` | 3 findings, each checked and a false positive (test-only storage keys, an example `Idempotency-Key`, Javadoc text); recorded in `.gitleaksignore` |
| Declared dependencies (7 POMs, 2 npm lock files) | No fixable HIGH or CRITICAL |
| Chart (6 services, 34 objects) and both Dockerfiles | No HIGH or CRITICAL misconfiguration; valid for Kubernetes 1.35 |
| Images, first scan | 9 fixable HIGH in Alpine packages (BusyBox, OpenSSL) in every backend image; 20 in npm's `tar` in the web image |
| Images, after the fixes (OS fixes at build time, no npm in the web image) | No fixable HIGH or CRITICAL, no secret, in all six |
| Terraform (2026-12-09: `bootstrap`, `stacks/global`, the tool image) | Formatted and valid; no HIGH or CRITICAL misconfiguration after the tool image stopped running as root (DS-0002). Lower findings and why they stay: [infra/terraform/README.md](../../infra/terraform/README.md#checks) |
| Monitoring (2026-12-09) | All six configurations valid; 12 alert rule tests pass; both dashboards valid, 38 Prometheus queries parse |

Each gate was shown to fail on a planted problem:

| Gate | Planted problem | Result |
|---|---|---|
| Secrets | A made-up GitHub token committed in a throwaway clone | 1 finding, exit 1 |
| API compatibility | An endpoint removed from a copy of a specification | `api-path-removed-without-deprecation`, exit 1 |
| Chart | `readOnlyRootFilesystem: false` | KSV-0014 (HIGH), exit 1 |
| Chart values | A misspelt key, `image.tag: latest`, `runAsNonRoot: false`, no tag | Refused by the schema or the chart |
| Image vulnerabilities | An old Alpine release (3.19.0) | 6 fixable HIGH, exit 1 |
| Image secrets | A made-up GitHub token in an image's `ENV` | 2 CRITICAL, exit 1 |
| Terraform | `block_public_acls = false` on the state bucket; a misaligned line; a misspelt argument | AWS-0086 (HIGH), exit 1; `fmt` diff, exit 3; `Unsupported argument`, exit 1 |
| Monitoring | A dashboard query with a stray brace; a dashboard using a data source that does not exist; two alert rules weakened (the memory alert counting -1 limits, the overdue-reconciliation alert without its "never ran" case) | `could not parse expression`, exit 1; `uses data source 'elastic', which is not provisioned`, exit 1; 3 rule tests failed |
