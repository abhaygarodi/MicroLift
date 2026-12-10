#!/usr/bin/env bash
# Checks the Jenkinsfile with Jenkins' own validator for declarative pipelines, in a throwaway
# Jenkins (Docker) with the plugins in plugins.lock.txt, the versions local CI runs. Catches
# syntax errors, unknown sections and options, and steps from plugins that are not installed,
# before a push.
# Usage: ci/jenkins/lint.sh [file]   (by default the Jenkinsfile)
source "$(dirname "$0")/../scripts/tools.sh"

# The Jenkins release of the controller image, so the check and local CI cannot drift apart.
JENKINS_IMAGE="$(awk '$1 == "FROM" && $2 ~ /^jenkins\/jenkins:/ { print $2; exit }' "$REPO_ROOT/ci/jenkins/Dockerfile")"
image="microlift/jenkins-lint:local"
container="microlift-jenkins-lint"
port=18099
jenkinsfile="$(cd "$(dirname "${1:-$REPO_ROOT/Jenkinsfile}")" && pwd)/$(basename "${1:-Jenkinsfile}")"

step "Jenkins with the pipeline's plugins"
# No "# syntax" line: Docker's built-in Dockerfile reader is enough and needs no download.
docker build --quiet --tag "$image" - >/dev/null <<DOCKERFILE
FROM $JENKINS_IMAGE
ENV JAVA_OPTS="-Djenkins.install.runSetupWizard=false"
COPY --chown=jenkins:jenkins <<'PLUGINS' /usr/share/jenkins/ref/plugins.txt
$(grep -vE '^\s*(#|$)' "$REPO_ROOT/ci/jenkins/plugins.lock.txt")
PLUGINS
RUN jenkins-plugin-cli --latest false --plugin-file /usr/share/jenkins/ref/plugins.txt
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
