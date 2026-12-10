#!/usr/bin/env bash
# Pushes a built and scanned image to the registry (ECR, or Nexus locally), then attaches its
# software bill of materials to it there (an OCI referrer), so the registry can say which
# packages every image carries. Run after scan-image.sh, which writes the SBOM. Docker must
# already be signed in to the registry (the pipeline does that).
# A tag is never overwritten (both registries refuse it): when the commit's image is already
# there, from an earlier build of the same commit, that image is kept and nothing is pushed;
# its SBOM is attached if that earlier build stopped before attaching it.
# The image's digest is written to build/ci/images/<service>.digest, so a deployment can pin it.
# Usage: ci/scripts/push-image.sh <service> <tag> <registry>
#   registry: for example 123456789012.dkr.ecr.ap-south-1.amazonaws.com, or localhost:8182
# For a registry in a container that serves plain HTTP (Nexus in ci/local):
# ORAS_DOCKER_ARGS="--network container:<registry container>" and ORAS_FLAGS="--plain-http".
source "$(dirname "$0")/tools.sh"

service="${1:?usage: push-image.sh <service> <tag> <registry>}"
tag="${2:?usage: push-image.sh <service> <tag> <registry>}"
registry="${3:?usage: push-image.sh <service> <tag> <registry>}"
repository="$registry/microlift/$service"
sbom="$CI_OUT/images/$service.cdx.json"
[[ -s "$sbom" ]] || { echo "no SBOM at $sbom: run scan-image.sh first" >&2; exit 2; }

docker_config="${DOCKER_CONFIG:-$HOME/.docker}"
# oras with the registry sign-in of Docker (read-only) and the SBOMs.
oras() {
  # shellcheck disable=SC2086 # ORAS_DOCKER_ARGS holds several words on purpose.
  docker run --rm ${ORAS_DOCKER_ARGS:-} \
    -v "$(host_path "$CI_OUT/images"):/workspace:ro" \
    -v "$(host_path "$docker_config"):/docker-config:ro" \
    "$ORAS_IMAGE" "$@"
}

# The registry's descriptor of a tag (JSON), or the error on standard error.
descriptor() {
  # shellcheck disable=SC2086 # ORAS_FLAGS holds several words on purpose.
  oras manifest fetch ${ORAS_FLAGS:-} --registry-config /docker-config/config.json --descriptor "$1"
}
digest_of() { sed -n 's/.*"digest": *"\(sha256:[0-9a-f]*\)".*/\1/p'; }

# Attaches the SBOM to the image, unless one is attached already.
attach_sbom() {
  local digest="$1"
  local referrers
  # shellcheck disable=SC2086 # ORAS_FLAGS holds several words on purpose.
  referrers="$(oras discover ${ORAS_FLAGS:-} --registry-config /docker-config/config.json --format json \
    --artifact-type application/vnd.cyclonedx+json "$repository@$digest")"
  if grep -q '"artifactType": *"application/vnd.cyclonedx+json"' <<< "$referrers"; then
    echo "its SBOM is attached already"
    return
  fi
  step "attach the SBOM to $repository@$digest"
  # shellcheck disable=SC2086 # ORAS_FLAGS holds several words on purpose.
  oras attach ${ORAS_FLAGS:-} --registry-config /docker-config/config.json \
    --artifact-type application/vnd.cyclonedx+json \
    --annotation "org.opencontainers.image.description=CycloneDX SBOM written by Trivy" \
    "$repository@$digest" "$service.cdx.json:application/vnd.cyclonedx+json"
}

# Pulled first, so a failed download is not taken for "not published yet" below.
docker image inspect "$ORAS_IMAGE" >/dev/null 2>&1 || docker pull --quiet "$ORAS_IMAGE" >/dev/null

# Only "not found" means the commit's image is not there yet. Any other answer (a refused
# sign-in, a registry that does not answer) stops here instead of pushing blind.
errors="$(mktemp)"
trap 'rm -f "$errors"' EXIT
if existing="$(descriptor "$repository:$tag" 2>"$errors")"; then
  digest="$(printf '%s' "$existing" | digest_of)"
  [[ "$digest" == sha256:* ]] || { echo "could not read the digest of $repository:$tag" >&2; exit 1; }
  echo "$digest" > "$CI_OUT/images/$service.digest"
  echo "$repository:$tag is already published ($digest): kept as it is"
  attach_sbom "$digest"
  exit 0
elif ! grep -qiE 'not found|manifest unknown' "$errors"; then
  echo "could not ask the registry whether $repository:$tag is published:" >&2
  cat "$errors" >&2
  exit 1
fi

step "docker push $repository:$tag"
docker tag "microlift/$service:$tag" "$repository:$tag"
docker push "$repository:$tag"
# As the registry has it: Docker's own record can name another digest (for an image pulled
# for several platforms, the digest of the whole set, of which only one was pushed).
digest="$(descriptor "$repository:$tag" | digest_of)"
[[ "$digest" == sha256:* ]] || { echo "could not read the pushed digest" >&2; exit 1; }
echo "$digest" > "$CI_OUT/images/$service.digest"

attach_sbom "$digest"

echo "Pushed $repository:$tag ($digest) with its SBOM"
