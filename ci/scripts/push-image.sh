#!/usr/bin/env bash
# Pushes a built and scanned image to the registry (ECR), then attaches its software bill of
# materials to it there (an OCI referrer), so the registry can say which packages every image
# carries. Run after scan-image.sh, which writes the SBOM. Docker must already be signed in to
# the registry (the pipeline does that with the agent's IAM role).
# The image's digest is written to build/ci/images/<service>.digest, so a deployment can pin it.
# Usage: ci/scripts/push-image.sh <service> <tag> <registry>
#   registry: for example 123456789012.dkr.ecr.ap-south-1.amazonaws.com
# For a test against a local registry only: ORAS_DOCKER_ARGS="--network container:<registry>"
# and ORAS_FLAGS="--plain-http".
source "$(dirname "$0")/tools.sh"

service="${1:?usage: push-image.sh <service> <tag> <registry>}"
tag="${2:?usage: push-image.sh <service> <tag> <registry>}"
registry="${3:?usage: push-image.sh <service> <tag> <registry>}"
repository="$registry/microlift/$service"
sbom="$CI_OUT/images/$service.cdx.json"
[[ -s "$sbom" ]] || { echo "no SBOM at $sbom: run scan-image.sh first" >&2; exit 2; }

step "docker push $repository:$tag"
docker tag "microlift/$service:$tag" "$repository:$tag"
docker push "$repository:$tag"
digest="$(docker image inspect --format '{{range .RepoDigests}}{{println .}}{{end}}' "$repository:$tag" \
  | grep "^$repository@" | head -n 1 | cut -d@ -f2)"
[[ "$digest" == sha256:* ]] || { echo "could not read the pushed digest" >&2; exit 1; }
echo "$digest" > "$CI_OUT/images/$service.digest"

step "attach the SBOM to $repository@$digest"
docker_config="${DOCKER_CONFIG:-$HOME/.docker}"
# shellcheck disable=SC2086 # ORAS_DOCKER_ARGS and ORAS_FLAGS hold several words on purpose.
docker run --rm ${ORAS_DOCKER_ARGS:-} \
  -v "$(host_path "$CI_OUT/images"):/workspace:ro" \
  -v "$(host_path "$docker_config"):/docker-config:ro" \
  "$ORAS_IMAGE" attach ${ORAS_FLAGS:-} --registry-config /docker-config/config.json \
  --artifact-type application/vnd.cyclonedx+json \
  --annotation "org.opencontainers.image.description=CycloneDX SBOM written by Trivy" \
  "$repository@$digest" "$service.cdx.json:application/vnd.cyclonedx+json"

echo "Pushed $repository:$tag ($digest) with its SBOM"
