#!/usr/bin/env bash
# Starts local CI (ci/local/compose.yaml) and sets up each part. Safe to run again: it only
# changes what is missing or different, except that it always restarts Jenkins (so a build in
# progress would end; it refuses to run during one) and recreates SonarQube's webhook to Jenkins.
#   1. ci/local/.env: random passwords and secrets, made once and kept (git-ignored; nothing is
#      printed);
#   2. the Jenkins images (controller and agent), and the SSH keys between them;
#   3. SonarQube: the admin password, a "jenkins" user with a token, and the webhook that tells
#      Jenkins a quality gate's result (signed with a shared secret);
#   4. Nexus: the admin password, no anonymous access, the Docker registry microlift-images,
#      and a "ci" user that may push only there and to the Maven repositories;
#   5. Jenkins, set up from ci/jenkins/casc.yaml with the agent and the job "microlift".
# Usage: ci/local/up.sh [--with-app] [--accept-nexus-eula]
#   --with-app: start even though the app stack is running (needs Docker memory for both).
#   --accept-nexus-eula: accept Sonatype's licence for Nexus Community Edition, which refuses
#     every upload until it is accepted. Read it first: https://links.sonatype.com/products/nxrm/ce-eula
source "$(dirname "$0")/../scripts/tools.sh"

with_app=false
accept_eula=false
for arg in "$@"; do
  case "$arg" in
    --with-app) with_app=true ;;
    --accept-nexus-eula) accept_eula=true ;;
    *) echo "unknown option: $arg (see the top of $0)" >&2; exit 2 ;;
  esac
done

here="$REPO_ROOT/ci/local"
env_file="$here/.env"
sonar_url="http://localhost:9100"
nexus_url="http://localhost:8181"
jenkins_url="http://localhost:8180"

compose() { docker compose -f "$(host_path "$here/compose.yaml")" "$@"; }

# --- ci/local/.env --------------------------------------------------------------------------

env_get() { { grep -m 1 "^$1=" "$env_file" 2>/dev/null || true; } | cut -d= -f2-; }
env_set() {
  local tmp
  tmp="$(mktemp)"
  { grep -v "^$1=" "$env_file" || true; } > "$tmp"
  printf '%s=%s\n' "$1" "$2" >> "$tmp"
  mv "$tmp" "$env_file"
}
# A random secret that also meets SonarQube's password rules (upper and lower case, a digit
# and a symbol).
new_secret() { printf 'Ml-%s' "$(od -An -tx1 -N24 /dev/urandom | tr -d ' \n')"; }
ensure_secret() { [[ -n "$(env_get "$1")" ]] || env_set "$1" "$(new_secret)"; }

# curl with the user name and password (and any secret data) passed in curl's config on
# standard input, so they never appear in a command line. Usage:
#   call USER:PASSWORD METHOD URL [DATA] [curl options...]
call() {
  local credentials="$1" method="$2" url="$3" data="${4:-}"
  shift 3
  if [[ $# -gt 0 ]]; then shift; fi
  data="${data//$'\n'/ }"
  {
    printf 'user = "%s"\n' "$credentials"
    if [[ -n "$data" ]]; then printf 'data = "%s"\n' "${data//\"/\\\"}"; fi
  } | curl -fsS -K - -X "$method" "$@" "$url"
}
jq() { docker run --rm -i --entrypoint /jq "$JQ_IMAGE" "$@"; }

if [[ ! -f "$env_file" ]]; then
  {
    echo "# Local CI secrets, written by ci/local/up.sh. Git-ignored: never commit or share it."
    echo "# The sign-in name is admin for Jenkins (http://localhost:8180), SonarQube"
    echo "# (http://localhost:9100) and Nexus (http://localhost:8181)."
  } > "$env_file"
fi
for name in JENKINS_ADMIN_PASSWORD SONARQUBE_ADMIN_PASSWORD SONARQUBE_DB_PASSWORD \
  SONARQUBE_WEBHOOK_SECRET NEXUS_ADMIN_PASSWORD NEXUS_CI_PASSWORD; do
  ensure_secret "$name"
done
[[ -n "$(env_get SONARQUBE_TOKEN)" ]] || env_set SONARQUBE_TOKEN ""

# --- A build in progress ----------------------------------------------------------------------

# Jenkins is restarted below, which would end it.
busy="$(call "admin:$(env_get JENKINS_ADMIN_PASSWORD)" GET "$jenkins_url/computer/api/json?tree=busyExecutors" \
  2>/dev/null | grep -o '"busyExecutors":[0-9]*' | cut -d: -f2 || true)"
if [[ -n "$busy" && "$busy" != 0 ]]; then
  echo "Jenkins is running a build; this script restarts Jenkins and would end it." >&2
  echo "Wait for it to finish (or stop it at $jenkins_url), then run this again." >&2
  exit 1
fi

# --- Memory -----------------------------------------------------------------------------------

if [[ "$with_app" == false ]]; then
  app="$(docker ps --filter label=com.docker.compose.project=microlift --format '{{.Names}}' | wc -l)"
  memory="$(docker info --format '{{.MemTotal}}')"
  # Docker reports a little less than it was given (12 GB shows as about 11.7 GiB).
  if ((app > 0 && memory < 23 * 512 * 1024 * 1024)); then
    echo "The app stack is running and Docker has $((memory / 1024 / 1024)) MB, not enough for both." >&2
    echo "Stop the app first (docker compose stop), or give Docker more memory and use --with-app." >&2
    exit 1
  fi
fi

# --- Images and keys --------------------------------------------------------------------------

step "Jenkins images (controller and agent)"
compose build --quiet jenkins jenkins-agent
# Creates the volumes (and containers) without starting anything. Existing containers are
# left as they are; each is recreated where it is started below.
compose create --no-recreate >/dev/null

step "SSH keys between the Jenkins controller and the agent"
docker run --rm --entrypoint bash -v microlift-ci-keys:/keys microlift/jenkins-agent:local -c '
  set -euo pipefail
  cd /keys
  [[ -s agent_ed25519 ]] || ssh-keygen -q -t ed25519 -N "" -C jenkins-controller -f agent_ed25519
  [[ -s host_ed25519_key ]] || ssh-keygen -q -t ed25519 -N "" -C "" -f host_ed25519_key
  # The controller (user 1000) reads its key; the agent copies the host key as root.
  chown 1000:1000 agent_ed25519
  chmod 600 agent_ed25519 host_ed25519_key
  # The public host key alone ("ssh-ed25519 AAAA..."), as the controller expects it.
  ssh-keygen -y -f host_ed25519_key | cut -d" " -f1,2 | tr -d "\n" > host_ed25519_key.pub
  chmod 644 agent_ed25519.pub host_ed25519_key.pub'
echo "ready"

# --- SonarQube --------------------------------------------------------------------------------

step "SonarQube and Nexus: start (the first start takes a few minutes)"
compose up -d --wait sonarqube nexus

step "SonarQube: admin password"
sonar_admin="admin:$(env_get SONARQUBE_ADMIN_PASSWORD)"
if call "admin:admin" GET "$sonar_url/api/authentication/validate" | grep -q '"valid":true'; then
  call "admin:admin" POST "$sonar_url/api/users/change_password" \
    "login=admin&previousPassword=admin&password=$(env_get SONARQUBE_ADMIN_PASSWORD)"
  echo "changed from the default"
fi
call "$sonar_admin" GET "$sonar_url/api/authentication/validate" | grep -q '"valid":true' \
  || { echo "SonarQube's admin password is not the one in ci/local/.env" >&2; exit 1; }
echo "ok"

step "SonarQube: user jenkins, its permissions and token"
if ! call "$sonar_admin" GET "$sonar_url/api/users/search?q=jenkins" | grep -q '"login":"jenkins"'; then
  # The user signs in only with its token: its password is random and not kept.
  call "$sonar_admin" POST "$sonar_url/api/users/create" \
    "login=jenkins&name=Jenkins&password=$(new_secret)" >/dev/null
fi
# Analyse code, and create a project on its first analysis.
for permission in scan provisioning; do
  call "$sonar_admin" POST "$sonar_url/api/permissions/add_user" "login=jenkins&permission=$permission"
done
token="$(env_get SONARQUBE_TOKEN)"
if [[ -z "$token" ]] || ! call "$token:" GET "$sonar_url/api/authentication/validate" | grep -q '"valid":true'; then
  call "$sonar_admin" POST "$sonar_url/api/user_tokens/revoke" "login=jenkins&name=jenkins-ci" || true
  token="$(call "$sonar_admin" POST "$sonar_url/api/user_tokens/generate" \
    "login=jenkins&name=jenkins-ci&type=USER_TOKEN" | jq -r .token)"
  [[ "$token" == squ_* ]] || { echo "SonarQube did not return a token" >&2; exit 1; }
  env_set SONARQUBE_TOKEN "$token"
  echo "new token saved in ci/local/.env"
else
  echo "token in ci/local/.env is valid"
fi

step "SonarQube: webhook to Jenkins"
# SonarQube sends webhooks to private addresses only where allowed. Jenkins is on the CI
# network, so that network's addresses are allowed, and nothing else.
subnet="$(docker network inspect microlift-ci --format '{{range .IPAM.Config}}{{println .Subnet}}{{end}}' \
  | grep -m 1 -E '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+/[0-9]+$' || true)"
[[ -n "$subnet" ]] || { echo "no IPv4 address range on the network microlift-ci" >&2; exit 1; }
call "$sonar_admin" POST "$sonar_url/api/settings/set" "key=sonar.validateWebhooks.allowedAddresses&values=$subnet"
for key in $(call "$sonar_admin" GET "$sonar_url/api/webhooks/list" \
  | jq -r '.webhooks[] | select(.name == "jenkins") | .key' | tr -d '\r'); do
  call "$sonar_admin" POST "$sonar_url/api/webhooks/delete" "webhook=$key"
done
call "$sonar_admin" POST "$sonar_url/api/webhooks/create" \
  "name=jenkins&url=http://jenkins:8080/sonarqube-webhook/&secret=$(env_get SONARQUBE_WEBHOOK_SECRET)" >/dev/null
echo "http://jenkins:8080/sonarqube-webhook/ (signed; addresses allowed: $subnet)"

# --- Nexus ------------------------------------------------------------------------------------

nexus_admin="admin:$(env_get NEXUS_ADMIN_PASSWORD)"
nexus() { call "$nexus_admin" "$@"; }

step "Nexus: admin password"
initial="$(docker exec microlift-ci-nexus cat /nexus-data/admin.password 2>/dev/null || true)"
if [[ -n "$initial" ]]; then
  call "admin:$initial" PUT "$nexus_url/service/rest/v1/security/users/admin/change-password" \
    "$(env_get NEXUS_ADMIN_PASSWORD)" -H 'Content-Type: text/plain'
  echo "changed from the first-start password"
fi
nexus GET "$nexus_url/service/rest/v1/status/check" >/dev/null \
  || { echo "Nexus' admin password is not the one in ci/local/.env" >&2; exit 1; }
echo "ok"

step "Nexus: licence (Community Edition)"
# Jenkins publishes to Nexus only once the licence is accepted (MICROLIFT_PUBLISH, casc.yaml).
export MICROLIFT_PUBLISH=false
eula="$(nexus GET "$nexus_url/service/rest/v1/system/eula")"
if printf '%s' "$eula" | jq -e '.accepted' >/dev/null; then
  MICROLIFT_PUBLISH=true
  echo "accepted"
elif [[ "$accept_eula" == true ]]; then
  # The acceptance is Sonatype's own text with "accepted" set to true.
  nexus POST "$nexus_url/service/rest/v1/system/eula" "$(printf '%s' "$eula" | jq -c '.accepted = true')" \
    -H 'Content-Type: application/json'
  MICROLIFT_PUBLISH=true
  echo "accepted now (--accept-nexus-eula)"
else
  echo "NOT accepted: Nexus refuses uploads until it is, so the pipeline skips its Publish stage."
  echo "Read the licence at https://links.sonatype.com/products/nxrm/ce-eula, then run"
  echo "ci/local/up.sh --accept-nexus-eula"
fi
# Kept in ci/local/.env too, so Jenkins started later with docker compose itself agrees.
env_set MICROLIFT_PUBLISH "$MICROLIFT_PUBLISH"

step "Nexus: no anonymous access; Docker sign-in enabled"
nexus PUT "$nexus_url/service/rest/v1/security/anonymous" \
  '{"enabled":false,"userId":"anonymous","realmName":"NexusAuthorizingRealm"}' \
  -H 'Content-Type: application/json' >/dev/null
realms="$(nexus GET "$nexus_url/service/rest/v1/security/realms/active" \
  | jq -c '. + ["DockerToken"] | unique')"
nexus PUT "$nexus_url/service/rest/v1/security/realms/active" "$realms" -H 'Content-Type: application/json'
echo "ok"

step "Nexus: Docker registry microlift-images on port 8182"
# Tags are never overwritten (allow_once), as in ECR: an image tag is a commit.
repository='{"name":"microlift-images","online":true,
  "storage":{"blobStoreName":"default","strictContentTypeValidation":true,"writePolicy":"allow_once"},
  "docker":{"v1Enabled":false,"forceBasicAuth":true,"httpPort":8182}}'
if nexus GET "$nexus_url/service/rest/v1/repositories/docker/hosted/microlift-images" >/dev/null 2>&1; then
  nexus PUT "$nexus_url/service/rest/v1/repositories/docker/hosted/microlift-images" "$repository" \
    -H 'Content-Type: application/json'
else
  nexus POST "$nexus_url/service/rest/v1/repositories/docker/hosted" "$repository" \
    -H 'Content-Type: application/json'
fi
echo "ok"

step "Nexus: role microlift-ci and user ci"
role='{"id":"microlift-ci","name":"microlift-ci",
  "description":"Push images to microlift-images and packages to the Maven repositories",
  "privileges":["nx-repository-view-docker-microlift-images-*",
    "nx-repository-view-maven2-maven-releases-*","nx-repository-view-maven2-maven-snapshots-*"],
  "roles":[]}'
if nexus GET "$nexus_url/service/rest/v1/security/roles/microlift-ci" >/dev/null 2>&1; then
  nexus PUT "$nexus_url/service/rest/v1/security/roles/microlift-ci" "$role" -H 'Content-Type: application/json'
else
  nexus POST "$nexus_url/service/rest/v1/security/roles" "$role" -H 'Content-Type: application/json' >/dev/null
fi
if nexus GET "$nexus_url/service/rest/v1/security/users?userId=ci" | jq -e 'any(.[]; .userId == "ci")' >/dev/null; then
  nexus PUT "$nexus_url/service/rest/v1/security/users/ci/change-password" \
    "$(env_get NEXUS_CI_PASSWORD)" -H 'Content-Type: text/plain'
else
  nexus POST "$nexus_url/service/rest/v1/security/users" \
    "{\"userId\":\"ci\",\"firstName\":\"Jenkins\",\"lastName\":\"CI\",\"emailAddress\":\"ci@microlift.invalid\",\"password\":\"$(env_get NEXUS_CI_PASSWORD)\",\"status\":\"active\",\"roles\":[\"microlift-ci\"]}" \
    -H 'Content-Type: application/json' >/dev/null
fi
echo "ok"

# --- Jenkins ----------------------------------------------------------------------------------

step "Jenkins: start with ci/jenkins/casc.yaml"
compose up -d --wait jenkins-agent
# Recreated each time, so it reads this run's secrets (the SonarQube token may be new).
compose up -d --wait --no-deps --force-recreate jenkins

jenkins_admin="admin:$(env_get JENKINS_ADMIN_PASSWORD)"
for _ in $(seq 1 40); do
  online="$(call "$jenkins_admin" GET "$jenkins_url/computer/agent-1/api/json?tree=offline" 2>/dev/null \
    | jq -r .offline 2>/dev/null || true)"
  [[ "$online" == false ]] && break
  sleep 3
done
[[ "$online" == false ]] || { echo "The agent did not come online: see Jenkins > Nodes > agent-1 > Log" >&2; exit 1; }
call "$jenkins_admin" GET "$jenkins_url/job/microlift/api/json" >/dev/null \
  || { echo "The job microlift was not created: see docker compose -f ci/local/compose.yaml logs jenkins" >&2; exit 1; }
echo "agent-1 online; job microlift ready"

cat <<EOF

Local CI is up. Sign in as admin; the passwords are in ci/local/.env.
  Jenkins    $jenkins_url
  SonarQube  $sonar_url
  Nexus      $nexus_url   (Docker registry: localhost:8182)
Run the pipeline: ci/local/build.sh [branch]. Stop it all: ci/local/down.sh.
EOF
if [[ "$MICROLIFT_PUBLISH" != true ]]; then
  echo
  echo "Nexus' licence is not accepted yet, so the pipeline skips its Publish stage: see above."
fi
