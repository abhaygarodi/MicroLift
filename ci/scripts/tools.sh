#!/usr/bin/env bash
# Shared by the scripts in ci/scripts. Each tool runs from a Docker image pinned by digest, so
# Jenkins and a developer's machine run exactly the same version. Needs bash and Docker only;
# works in Git Bash on Windows too.
set -euo pipefail

HELM_IMAGE="alpine/helm:4.3.2@sha256:a3b9d617c0c30a6c488cebb429c4ba83995a26dc2184599af5fd408a361b2e67"
KUBECONFORM_IMAGE="ghcr.io/yannh/kubeconform:v0.7.0@sha256:85dbef6b4b312b99133decc9c6fc9495e9fc5f92293d4ff3b7e1b30f5611823c"
TRIVY_IMAGE="aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36"
ORAS_IMAGE="ghcr.io/oras-project/oras:v1.3.0@sha256:6ce045ce069a89934d6666b8b49f9c4c0145201bd6de6dbe2aee267814c55468"
GITLEAKS_IMAGE="ghcr.io/gitleaks/gitleaks:v8.30.1@sha256:c00b6bd0aeb3071cbcb79009cb16a60dd9e0a7c60e2be9ab65d25e6bc8abbb7f"
OASDIFF_IMAGE="tufin/oasdiff:v1.42.0@sha256:e40b7fc48900e9d25da18a3dfe0d81b6df2ffa15f3e118b93ee75292ce3b7f6e"
TERRAFORM_IMAGE="hashicorp/terraform:1.17.3@sha256:6d6999dfef9c3b8c2e2b34bd13cd8c5f856b17565933d505c62add4893891a0f"
AWS_CLI_IMAGE="amazon/aws-cli:2.43.5@sha256:3919b7efc68a94246b3b602a2dfb80ebfe4335374bce8132ba2f5fea6892e184"
JQ_IMAGE="ghcr.io/jqlang/jq:1.8.1@sha256:4f34c6d23f4b1372ac789752cc955dc67c2ae177eb1b5860b75cdc5091ce6f91"
K6_IMAGE="grafana/k6:2.4.0@sha256:d41bb79cd8de5a7ad619b53570e3712633e8bff0937010a5c6c57a4747e7a276"
SONAR_SCANNER_IMAGE="sonarsource/sonar-scanner-cli:12.5.0.4351_8.5.0@sha256:8bb84373f00346f9a579adb7ccb2999f8cd050ab7167fa9ae08a16069de03c84"

# The Kubernetes version the rendered objects are checked against (the EKS version, Phase 8).
KUBERNETES_VERSION="${KUBERNETES_VERSION:-1.35.0}"
# Trivy's vulnerability database is kept in this Docker volume between runs.
TRIVY_CACHE_VOLUME="${TRIVY_CACHE_VOLUME:-microlift-trivy-cache}"
# Terraform's downloaded providers are kept in this Docker volume between runs.
TERRAFORM_PLUGIN_VOLUME="${TERRAFORM_PLUGIN_VOLUME:-microlift-terraform-plugins}"
# Where Maven keeps downloaded packages on this machine.
MAVEN_REPOSITORY="${MAVEN_REPOSITORY:-$HOME/.m2/repository}"

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# Reports, rendered objects and SBOMs; git-ignored.
CI_OUT="$REPO_ROOT/build/ci"

# Git Bash would rewrite arguments such as /src into Windows paths; Docker needs them as given.
export MSYS_NO_PATHCONV=1

# A path on this machine as Docker expects it in -v (a Windows path under Git Bash).
host_path() {
  if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else printf '%s' "$1"; fi
}

# The services, from their values files in deploy/helm/services.
services() {
  local file
  for file in "$REPO_ROOT"/deploy/helm/services/*.yaml; do basename "$file" .yaml; done
}

# compose_image NAME: the image compose.yaml runs for NAME (for example prom/prometheus), so a
# check uses exactly the version that runs.
compose_image() {
  awk -v name="$1" '$1 == "image:" && index($2, name ":") == 1 { print $2; exit }' "$REPO_ROOT/compose.yaml"
}

# The port a service listens on, from its values file.
service_port() {
  awk '/^port:/ { print $2 }' "$REPO_ROOT/deploy/helm/services/$1.yaml"
}

# run_tool IMAGE ARGS...: runs a tool with the repository at /src (read-only) as its folder.
run_tool() {
  local image="$1"
  shift
  docker run --rm -v "$(host_path "$REPO_ROOT"):/src:ro" -w /src "$image" "$@"
}

# trivy ARGS...: Trivy with the repository at /src (read-only), build/ci at /out, its
# database cache, and the Docker socket so it can read images built on this machine.
# The local Maven repository is lent to it (read-only) when there is one, so it reads the
# POMs the build already downloaded instead of asking Maven Central, which limits how many
# requests one address may send.
trivy() {
  mkdir -p "$CI_OUT"
  local maven=()
  [[ -d "$MAVEN_REPOSITORY" ]] && maven=(-v "$(host_path "$MAVEN_REPOSITORY"):/root/.m2/repository:ro")
  docker run --rm \
    -v /var/run/docker.sock:/var/run/docker.sock \
    -v "$TRIVY_CACHE_VOLUME:/root/.cache/trivy" \
    -v "$(host_path "$REPO_ROOT"):/src:ro" \
    -v "$(host_path "$CI_OUT"):/out" \
    "${maven[@]}" \
    -w /src "$TRIVY_IMAGE" "$@"
}

# The commit checked out (git is run from inside the repository: with MSYS_NO_PATHCONV set,
# Git for Windows cannot read a /c/... path).
head_commit() { (cd "$REPO_ROOT" && git rev-parse HEAD); }

step() { printf '\n==> %s\n' "$*"; }
