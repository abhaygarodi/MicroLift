#!/usr/bin/env bash
# Runs the pipeline in the local Jenkins for one branch, prints its log as it runs, and exits
# with its result: 0 when the build passed. The build uses the branch's last commit: commit
# first, the working folder is not read.
# Usage: ci/local/build.sh [branch]   (by default the branch checked out)
source "$(dirname "$0")/../scripts/tools.sh"

env_file="$REPO_ROOT/ci/local/.env"
jenkins_url="http://localhost:8180"
branch="${1:-$(cd "$REPO_ROOT" && git rev-parse --abbrev-ref HEAD)}"
# A branch's job is named after it with "/" encoded, and the URL encodes it again.
job="$jenkins_url/job/microlift/job/$(printf '%s' "$branch" | sed 's|/|%252F|g')"

[[ -f "$env_file" ]] || { echo "No ci/local/.env: run ci/local/up.sh first" >&2; exit 2; }
password="$(grep -m 1 '^JENKINS_ADMIN_PASSWORD=' "$env_file" | cut -d= -f2-)"
cookies="$(mktemp)"
trap 'rm -f "$cookies"' EXIT

# curl as admin; the password goes through curl's config on standard input, never a command line.
jenkins() {
  printf 'user = "admin:%s"\n' "$password" \
    | curl -fsS -K - -b "$(host_path "$cookies")" -c "$(host_path "$cookies")" "$@"
}
crumb="$(jenkins "$jenkins_url/crumbIssuer/api/xml?xpath=concat(//crumbRequestField,%22:%22,//crumb)")"
post() { jenkins -X POST -H "$crumb" -o /dev/null "$@"; }
field() { sed -n "s/.*\"$1\":\([^,}]*\).*/\1/p" | tr -d '"'; }

step "Find the branches (scan the repository)"
post "$jenkins_url/job/microlift/build?delay=0"
for _ in $(seq 1 60); do
  jenkins -o /dev/null "$job/api/json" 2>/dev/null && break
  sleep 3
done
jenkins -o /dev/null "$job/api/json" 2>/dev/null \
  || { echo "No job for branch $branch: it needs a Jenkinsfile, and commits must be in this repository" >&2; exit 2; }

number="$(jenkins "$job/api/json?tree=nextBuildNumber" | field nextBuildNumber)"
step "Build $branch #$number ($job/$number/)"
post "$job/build?delay=0"
until jenkins -o /dev/null "$job/$number/api/json" 2>/dev/null; do sleep 3; done

# The log as it grows: Jenkins says how far it has sent (X-Text-Size) and whether more is coming.
# Its hidden markup (links between log lines and steps, ESC[8m...ESC[0m) is removed.
offset=0
while true; do
  headers="$(mktemp)"
  jenkins -D "$(host_path "$headers")" "$job/$number/logText/progressiveText?start=$offset" \
    | sed -u -E $'s/\x1b\\[8mha:[^\x1b]*\x1b\\[0m//g'
  offset="$(tr -d '\r' < "$headers" | sed -n 's/^[Xx]-[Tt]ext-[Ss]ize: //p')"
  more="$(tr -d '\r' < "$headers" | grep -ci '^x-more-data: true' || true)"
  rm -f "$headers"
  [[ "$more" -gt 0 ]] || break
  sleep 5
done

result="$(jenkins "$job/$number/api/json?tree=result" | field result)"
echo
echo "Result: $result ($job/$number/)"
[[ "$result" == SUCCESS ]]
