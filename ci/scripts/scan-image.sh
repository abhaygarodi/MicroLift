#!/usr/bin/env bash
# Scans one built image with Trivy:
#   1. every known vulnerability in its OS packages and the app's libraries, kept as a report,
#      and the image's software bill of materials (CycloneDX) made from it for the registry;
#   2. the gate: fails on any HIGH or CRITICAL vulnerability that has a fix (accepted
#      exceptions are in .trivyignore.yaml, each with a reason and an end date);
#   3. secrets: fails on any HIGH or CRITICAL secret in the image's settings and history
#      (ENV, build arguments) or in the files under /app. The base image's own folders are
#      not read for secrets: reading the whole JDK takes minutes and finds nothing of ours.
# Output in build/ci/images: <service>.trivy.json (everything found), <service>.cdx.json (SBOM).
# Usage: ci/scripts/scan-image.sh <service> [tag]
source "$(dirname "$0")/tools.sh"

service="${1:?usage: scan-image.sh <service> [tag]}"
tag="${2:-$(head_commit)}"
image="microlift/$service:$tag"
mkdir -p "$CI_OUT/images"

step "Trivy: every known vulnerability in $image"
trivy image --quiet --timeout 30m --scanners vuln --list-all-pkgs \
  --format json --output "/out/images/$service.trivy.json" "$image"

step "SBOM: build/ci/images/$service.cdx.json"
trivy convert --quiet --format cyclonedx --output "/out/images/$service.cdx.json" \
  "/out/images/$service.trivy.json"

step "Gate: fixable HIGH or CRITICAL vulnerabilities"
# The image was just analysed, so this pass reads the cache and only filters.
trivy image --quiet --timeout 30m --scanners vuln --severity HIGH,CRITICAL --ignore-unfixed \
  --ignorefile /src/.trivyignore.yaml --exit-code 1 "$image"

step "Gate: HIGH or CRITICAL secrets"
trivy image --quiet --timeout 30m --scanners secret --image-config-scanners secret \
  --skip-dirs /bin,/etc,/lib,/opt,/sbin,/usr,/var,/root,/home,/media,/mnt,/srv,/run \
  --severity HIGH,CRITICAL --ignorefile /src/.trivyignore.yaml --exit-code 1 "$image"

echo "$image: no fixable HIGH or CRITICAL vulnerability, no secret"
