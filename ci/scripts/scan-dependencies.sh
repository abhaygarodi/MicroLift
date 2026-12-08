#!/usr/bin/env bash
# Looks for known vulnerabilities in the dependencies the source declares: the npm lock files
# (development packages too) and the Maven POMs. Fails on any HIGH or CRITICAL one that has a
# fix; accepted exceptions are in .trivyignore.yaml. The images are scanned again after the
# build (scan-image.sh), which also covers the operating system packages.
# Run it after the Maven build: Trivy then reads the POMs from the local Maven repository.
# Usage: ci/scripts/scan-dependencies.sh
source "$(dirname "$0")/tools.sh"

# Only the files that declare dependencies are copied out: walking the whole repository,
# node_modules included, is slow.
sources="$CI_OUT/dependencies"
rm -rf "$sources"
mkdir -p "$sources"
(
  cd "$REPO_ROOT"
  git ls-files -- '*package-lock.json' 'pom.xml' '*/pom.xml' | while read -r file; do
    mkdir -p "$sources/$(dirname "$file")"
    cp "$file" "$sources/$file"
  done
)

step "Trivy: dependencies declared in the source"
trivy fs --quiet --scanners vuln --include-dev-deps --severity HIGH,CRITICAL --ignore-unfixed \
  --ignorefile /src/.trivyignore.yaml --exit-code 1 /out/dependencies
echo "No fixable HIGH or CRITICAL vulnerability in the declared dependencies"
