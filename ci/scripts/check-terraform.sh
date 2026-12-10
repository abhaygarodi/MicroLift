#!/usr/bin/env bash
# Checks the Terraform code without touching AWS: formatting, that each root module sets up
# with the provider versions in its lock file and is valid, and Trivy's misconfiguration
# checks (fails on HIGH or CRITICAL; accepted exceptions are in .trivyignore.yaml).
# Usage: ci/scripts/check-terraform.sh
source "$(dirname "$0")/tools.sh"

# A clean copy of the code (no .terraform folders from earlier runs on this machine). Files an
# older version of this script left as root (Terraform runs as root in its container) are
# removed by a container too.
work="$CI_OUT/terraform"
rm -rf "$work" 2>/dev/null \
  || docker run --rm -v "$(host_path "$CI_OUT"):/out" --entrypoint rm "$TERRAFORM_IMAGE" -rf /out/terraform
mkdir -p "$work"
(
  cd "$REPO_ROOT"
  git ls-files --cached --others --exclude-standard -- infra/terraform | while read -r file; do
    [[ -f "$file" ]] || continue
    target="$work/${file#infra/terraform/}"
    mkdir -p "$(dirname "$target")"
    cp "$file" "$target"
  done
)

# Terraform's data folder (providers, modules) stays inside the container, so nothing it
# writes as root is left in the workspace for a later build, not running as root, to delete.
tf() {
  local folder="$1"
  shift
  docker run --rm -v "$(host_path "$work"):/work" -w "/work/$folder" \
    -v "$TERRAFORM_PLUGIN_VOLUME:/plugins" -e TF_PLUGIN_CACHE_DIR=/plugins -e TF_DATA_DIR=/tmp/terraform \
    -e TF_IN_AUTOMATION=1 -e TF_INPUT=0 --entrypoint sh "$TERRAFORM_IMAGE" -c "$1"
}

step "terraform fmt"
tf . 'terraform fmt -check -recursive -diff'

# Root modules are the folders with a versions.tf outside modules/.
mapfile -t roots < <(cd "$work" && find . -name versions.tf -not -path './modules/*' -printf '%h\n' | sed 's|^\./||' | sort)
for module in "${roots[@]}"; do
  step "terraform validate: $module"
  # In one container: validate needs what init put in the data folder.
  tf "$module" 'terraform init -backend=false -input=false -lockfile=readonly >/dev/null && terraform validate'
done

step "Trivy: Terraform misconfigurations"
trivy config --quiet --severity HIGH,CRITICAL --ignorefile /src/.trivyignore.yaml \
  --skip-dirs '**/.terraform' --exit-code 1 /out/terraform
echo "No HIGH or CRITICAL misconfiguration in the Terraform code"
