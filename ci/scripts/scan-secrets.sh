#!/usr/bin/env bash
# Looks for secrets in the commits being checked (gitleaks), before anything is built. Fails on
# any finding not listed in .gitleaksignore, where findings checked by hand are recorded.
# Values are never printed; the report (also redacted) is build/ci/secrets/gitleaks.json.
# Usage: ci/scripts/scan-secrets.sh [commits]
#   commits: a git log range, by default the commits not on origin/main; "--all" scans the
#   whole history.
source "$(dirname "$0")/tools.sh"

range="${1:-origin/main..HEAD}"
out="$CI_OUT/secrets"
rm -rf "$out"
mkdir -p "$out"

step "gitleaks: secrets in $range"
docker run --rm \
  -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' \
  -v "$(host_path "$REPO_ROOT"):/src:ro" -v "$(host_path "$out"):/out" -w /src \
  "$GITLEAKS_IMAGE" git --no-banner --redact=100 --exit-code 1 --log-opts="$range" \
  --report-format json --report-path /out/gitleaks.json /src
