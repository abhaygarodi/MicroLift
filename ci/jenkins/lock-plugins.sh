#!/usr/bin/env bash
# Writes ci/jenkins/plugins.lock.txt: for each plugin in plugins.txt and every plugin it needs,
# the newest version the pinned Jenkins release (ci/jenkins/Dockerfile) supports, one
# "name:version" per line. The controller image and lint.sh install exactly these versions, so
# a rebuild months later gets the same Jenkins. Run it to take plugin updates, rebuild with
# ci/local/up.sh, and commit plugins.txt with plugins.lock.txt.
# Usage: ci/jenkins/lock-plugins.sh
source "$(dirname "$0")/../scripts/tools.sh"

jenkins_image="$(awk '$1 == "FROM" && $2 ~ /^jenkins\/jenkins:/ { print $2; exit }' "$REPO_ROOT/ci/jenkins/Dockerfile")"
[[ -n "$jenkins_image" ]] || { echo "no jenkins/jenkins image in ci/jenkins/Dockerfile" >&2; exit 1; }
image="microlift/jenkins-plugin-lock:local"
lock="$REPO_ROOT/ci/jenkins/plugins.lock.txt"

step "newest plugin versions for $jenkins_image"
# No "# syntax" line: Docker's built-in Dockerfile reader is enough and needs no download.
# LOCK_TIME changes on every run, so Docker never reuses an earlier answer to "newest".
docker build --quiet --tag "$image" --build-arg "LOCK_TIME=$(date +%s)" - >/dev/null <<DOCKERFILE
FROM $jenkins_image
COPY <<'PLUGINS' /tmp/plugins.txt
$(grep -vE '^\s*(#|$)' "$REPO_ROOT/ci/jenkins/plugins.txt")
PLUGINS
ARG LOCK_TIME
RUN jenkins-plugin-cli --plugin-file /tmp/plugins.txt
DOCKERFILE

# Each plugin's version is in its archive's manifest (Plugin-Version).
{
  echo "# Written by ci/jenkins/lock-plugins.sh from plugins.txt for"
  echo "# $jenkins_image. Do not edit by hand."
  docker run --rm --entrypoint bash "$image" -c '
    cd /usr/share/jenkins/ref/plugins
    for file in *.jpi; do
      version="$(unzip -p "$file" META-INF/MANIFEST.MF 2>/dev/null | tr -d "\r" | sed -n "s/^Plugin-Version: //p")"
      echo "${file%.jpi}:$version"
    done' | sort
} > "$lock"
docker image rm "$image" >/dev/null

grep -q ':$' "$lock" && { echo "a plugin without a version in $lock" >&2; exit 1; }
echo "$(grep -vc '^#' "$lock") plugins in ci/jenkins/plugins.lock.txt"
