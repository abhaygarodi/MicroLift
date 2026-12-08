#!/usr/bin/env bash
# Checks the Jenkinsfile with Jenkins' own validator for declarative pipelines, in a throwaway
# Jenkins (Docker) with the plugins in plugins.txt. Catches syntax errors, unknown sections and
# options, and steps from plugins that are not installed, before a push.
# Usage: ci/jenkins/lint.sh [file]   (by default the Jenkinsfile)
source "$(dirname "$0")/../scripts/tools.sh"

JENKINS_IMAGE="jenkins/jenkins:2.580.3-lts-jdk21@sha256:161ec15b027ea80911256552191034bf2aaede1aa39dd06ca1fef60d9b585be5"
image="microlift/jenkins-lint:local"
container="microlift-jenkins-lint"
port=18099
jenkinsfile="$(cd "$(dirname "${1:-$REPO_ROOT/Jenkinsfile}")" && pwd)/$(basename "${1:-Jenkinsfile}")"

step "Jenkins with the pipeline's plugins"
docker build --quiet --tag "$image" - >/dev/null <<DOCKERFILE
# syntax=docker/dockerfile:1
FROM $JENKINS_IMAGE
ENV JAVA_OPTS="-Djenkins.install.runSetupWizard=false"
COPY --chown=jenkins:jenkins <<'PLUGINS' /usr/share/jenkins/ref/plugins.txt
$(grep -vE '^\s*(#|$)' "$REPO_ROOT/ci/jenkins/plugins.txt")
PLUGINS
RUN jenkins-plugin-cli --plugin-file /usr/share/jenkins/ref/plugins.txt
DOCKERFILE

docker rm -f "$container" >/dev/null 2>&1 || true
docker run -d --name "$container" -p "127.0.0.1:$port:8080" "$image" >/dev/null
trap 'docker rm -f "$container" >/dev/null 2>&1 || true' EXIT
until curl -fsS "http://127.0.0.1:$port/login" >/dev/null 2>&1; do sleep 2; done

step "validate the Jenkinsfile"
cookies="$CI_OUT/jenkins-lint.cookies"
mkdir -p "$CI_OUT"
crumb="$(curl -fsS -c "$(host_path "$cookies")" "http://127.0.0.1:$port/crumbIssuer/api/xml?xpath=concat(//crumbRequestField,%22:%22,//crumb)")"
result="$(curl -fsS -b "$(host_path "$cookies")" -H "$crumb" -X POST \
  -F "jenkinsfile=<$(host_path "$jenkinsfile")" \
  "http://127.0.0.1:$port/pipeline-model-converter/validate")"
rm -f "$cookies"
echo "$result"
[[ "$result" == *"successfully validated"* ]]
