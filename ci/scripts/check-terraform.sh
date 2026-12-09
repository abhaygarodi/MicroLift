#!/usr/bin/env bash
# Checks the Terraform code without touching AWS: formatting, that each root module sets up
# with the provider versions in its lock file and is valid, and Trivy's misconfiguration
# checks (fails on HIGH or CRITICAL; accepted exceptions are in .trivyignore.yaml).
# Usage: ci/scripts/check-terraform.sh
source "$(dirname "$0")/tools.sh"

# A clean copy of the code (no .terraform folders from earlier runs on this machine).
work="$CI_OUT/terraform"
rm -rf "$work"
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

tf() {
  local folder="$1"
  shift
  docker run --rm -v "$(host_path "$work"):/work" -w "/work/$folder" \
    -v "$TERRAFORM_PLUGIN_VOLUME:/plugins" -e TF_PLUGIN_CACHE_DIR=/plugins \
    -e TF_IN_AUTOMATION=1 -e TF_INPUT=0 "$TERRAFORM_IMAGE" "$@"
}

step "terraform fmt"
tf . fmt -check -recursive -diff

# Root modules are the folders with a versions.tf outside modules/.
mapfile -t roots < <(cd "$work" && find . -name versions.tf -not -path './modules/*' -printf '%h\n' | sed 's|^\./||' | sort)
for module in "${roots[@]}"; do
  step "terraform validate: $module"
  tf "$module" init -backend=false -input=false -lockfile=readonly >/dev/null
  tf "$module" validate
done

step "Trivy: Terraform misconfigurations"
trivy config --quiet --severity HIGH,CRITICAL --ignorefile /src/.trivyignore.yaml \
  --skip-dirs '**/.terraform' --exit-code 1 /out/terraform
echo "No HIGH or CRITICAL misconfiguration in the Terraform code"
