#!/usr/bin/env bash
# Compares each API specification in docs/api with the same file on the base branch and fails
# on a breaking change: a removed endpoint or field, a new required field, a narrower type.
# The web app and Razorpay's webhooks call these APIs, and during a rolling release old and
# new versions run side by side. To remove something, mark it deprecated in one release and
# remove it in a later one; oasdiff accepts that.
# A specification the base branch does not have yet is new, so there is nothing to compare.
# Usage: ci/scripts/check-api.sh [base]   (base: a git ref, by default origin/main)
source "$(dirname "$0")/tools.sh"

base="${1:-origin/main}"
out="$CI_OUT/api"
rm -rf "$out"
mkdir -p "$out/base" "$out/head"

compared=0
for spec in $(cd "$REPO_ROOT" && git ls-files 'docs/api/*.json'); do
  name="$(basename "$spec")"
  if ! (cd "$REPO_ROOT" && git cat-file -e "$base:$spec" 2>/dev/null); then
    echo "$spec: new (not on $base)"
    continue
  fi
  (cd "$REPO_ROOT" && git show "$base:$spec") > "$out/base/$name"
  cp "$REPO_ROOT/$spec" "$out/head/$name"
  step "oasdiff breaking: $spec against $base"
  docker run --rm -v "$(host_path "$out"):/api:ro" "$OASDIFF_IMAGE" \
    breaking "/api/base/$name" "/api/head/$name" --fail-on ERR
  compared=$((compared + 1))
done
echo "API specifications compared with $base: $compared"
