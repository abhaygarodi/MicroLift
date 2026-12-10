#!/usr/bin/env bash
# Sends the web app (web/) to SonarQube as the project microlift-web, with Jest's coverage report
# (web/coverage/lcov.info, written by npm run verify). The backend is analysed by Maven instead.
# Needs SONAR_HOST_URL and a token (SONAR_TOKEN, or SONAR_AUTH_TOKEN as Jenkins' withSonarQubeEnv
# sets it). When SonarQube runs in Docker, SONAR_DOCKER_NETWORK names its network, so the
# scanner can reach it by name.
# Usage: ci/scripts/sonar-web.sh
source "$(dirname "$0")/tools.sh"

: "${SONAR_HOST_URL:?set SONAR_HOST_URL, or run inside withSonarQubeEnv}"
SONAR_TOKEN="${SONAR_TOKEN:-${SONAR_AUTH_TOKEN:-}}"
[[ -n "$SONAR_TOKEN" ]] || { echo "no SonarQube token: set SONAR_TOKEN" >&2; exit 2; }
export SONAR_HOST_URL SONAR_TOKEN

web="$REPO_ROOT/web"
[[ -s "$web/coverage/lcov.info" ]] \
  || echo "No web/coverage/lcov.info (npm run verify writes it): the analysis has no coverage" >&2

step "SonarQube analysis: microlift-web"
# The working folder is in web/, not the image's /tmp: Jenkins finds the analysis there
# (.scannerwork/report-task.txt) and waits for this project's quality gate, not another's.
# The folder is mounted at its own path, so the file paths in lcov.info are found. The token
# is passed by name from the environment, not on the command line.
docker run --rm --network "${SONAR_DOCKER_NETWORK:-bridge}" \
  -e SONAR_HOST_URL -e SONAR_TOKEN \
  -v "$(host_path "$web"):$web" -w "$web" \
  "$SONAR_SCANNER_IMAGE" \
  -Dsonar.projectKey=microlift-web \
  "-Dsonar.projectName=MicroLift web" \
  "-Dsonar.projectBaseDir=$web" \
  "-Dsonar.working.directory=$web/.scannerwork" \
  -Dsonar.sources=src \
  "-Dsonar.exclusions=src/lib/api/generated/**,src/**/*.test.ts,src/**/*.test.tsx" \
  -Dsonar.tests=src \
  "-Dsonar.test.inclusions=src/**/*.test.ts,src/**/*.test.tsx" \
  -Dsonar.javascript.lcov.reportPaths=coverage/lcov.info
