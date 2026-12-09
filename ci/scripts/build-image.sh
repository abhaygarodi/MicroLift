#!/usr/bin/env bash
# Builds one service's image as microlift/<service>:<tag>, always from the newest base image.
# The image is labelled with the commit it was built from (OCI annotations).
# Usage: ci/scripts/build-image.sh <service> [tag]   (tag: the commit, by default HEAD)
source "$(dirname "$0")/tools.sh"

service="${1:?usage: build-image.sh <service> [tag]}"
commit="$(head_commit)"
tag="${2:-$commit}"
[[ -f "$REPO_ROOT/deploy/helm/services/$service.yaml" ]] || { echo "unknown service: $service" >&2; exit 2; }

args=(
  --pull
  --tag "microlift/$service:$tag"
  --label "org.opencontainers.image.title=microlift-$service"
  --label "org.opencontainers.image.revision=$commit"
  --label "org.opencontainers.image.created=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  --label "org.opencontainers.image.source=https://github.com/abhaygarodi/MicroLift"
)
if [[ "$service" == web ]]; then
  context="$REPO_ROOT/web"
else
  context="$REPO_ROOT/backend"
  args+=(--build-arg "SERVICE=$service" --build-arg "PORT=$(service_port "$service")")
fi

step "docker build microlift/$service:$tag"
docker build "${args[@]}" "$(host_path "$context")"
