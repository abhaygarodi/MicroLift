# 0012 - Container images, one Helm chart and the checks before an image is published

**Status:** Accepted | **Date:** 2026-12-08

## Context
Six services (the gateway, four backend services and the web app) are to run on Kubernetes
(EKS, Phase 8). Their images ran as a non-root user, but by name only, so Kubernetes could
not verify it; they could write anywhere in their own file system; and nothing checked the
images, the Dockerfiles or the Kubernetes objects for known vulnerabilities or unsafe
settings. ADR 0008 chose Jenkins, Trivy, ECR and Argo CD; this ADR records how the images and
the chart are built and checked.

## Decision
- **One chart for every service** (`deploy/helm/microlift-service`). The services differ in
  port, settings, secrets and callers, not in shape. Values come in layers: the chart's
  defaults, one file per service, the environment's file (GitOps repository) and the image
  tag. A JSON schema refuses unknown keys and unsafe values.
- **Images run as user 10001 with a read-only file system.** The user is given by number
  (`USER 10001:10001`), so `runAsNonRoot` is enforced. The app's files belong to root and
  cannot be changed by the app. Only `/tmp` (and the web app's `.next/cache`) can be written,
  as size-limited empty folders. Every Linux capability is dropped, privilege escalation is
  off, and the seccomp profile is the runtime's default. Pods get no Kubernetes API token.
  `compose.yaml` applies the same restrictions, so every local test runs under them.
- **Secrets are never in the chart.** Each service names the keys it needs; they are read
  one by one from a Kubernetes Secret written by External Secrets (Phase 8). A missing key
  stops the pod from starting instead of letting the app start without it.
- **Each service accepts connections only from its known callers** (NetworkPolicy), for
  example the donation service from the gateway only. Outgoing connections are limited by
  AWS security groups (Phase 8).
- **Releases keep capacity**: a new pod must be ready before an old one stops; a stopping pod
  keeps serving for 10 seconds while the load balancer lets go of it; node maintenance moves
  one pod at a time. Liveness checks only the process itself, never the database or other
  services, so an outage elsewhere does not restart every pod.
- **Checks before publishing, all failing the build:** gitleaks on the commits; oasdiff on
  the API specifications; Trivy on the declared dependencies; Helm lint with the schema,
  kubeconform and Trivy on the chart and the Dockerfiles; Trivy on each built image for
  vulnerabilities that have a fix (HIGH and CRITICAL) and for secrets. Accepted findings are
  listed with a reason (and, for Trivy, an end date) in `.gitleaksignore` and
  `.trivyignore.yaml`.
- **Every tool runs from a Docker image pinned by digest**, from scripts in `ci/scripts` that
  Jenkins and developers run alike.
- **Base images are followed by tag, not pinned by digest**, built with `--pull`, and the
  operating system's security fixes are installed during the build. Pinned digests without a
  bot to update them would keep known vulnerabilities in the images.
- **The SBOM is Trivy's CycloneDX document**, made from the same scan as the gate, archived
  with the build and attached to the image in ECR as an OCI referrer (ORAS).
- **Images are tagged with the full commit id** and deployed by digest (Phase 8).

Not chosen:
- A chart per service: six copies of the same templates to keep in step.
- Docker BuildKit's SBOM attestations: they are made while pushing, so the image would be in
  the registry before it is scanned.
- Distroless base images: the health check in the image needs a shell and `wget`, and the
  Alpine images scan clean. To be looked at again with image signing.
- Kubeaudit (archived in 2024; ADR 0008).

## Consequences
- Two builds of the same commit can differ in operating system packages, because the build
  installs the fixes available that day. An image is built once per commit and then promoted
  by digest, so what was scanned is what runs.
- A service that starts writing to its disk outside `/tmp` fails with "read-only file
  system"; the live checks and browser tests would show it.
- The first scans found 9 HIGH vulnerabilities with fixes in the Alpine packages (BusyBox,
  OpenSSL), cleared by installing the fixes at build time, and 20 HIGH in the `tar` package
  inside npm in the Node.js base image. The web image no longer ships npm, npx, Corepack
  or Yarn; the server needs only `node`. None were in the application's own libraries.
- Images are not signed yet; signing with a key in AWS KMS comes with ECR (Phase 8).
- `deploy/helm/local-cluster/up.sh` installs the chart in a throwaway k3s cluster with the
  restricted Pod Security Standard enforced; the live checks and browser tests pass
  against it. EKS-specific parts (load balancer, External Secrets, IAM roles) are checked
  in Phase 8.
