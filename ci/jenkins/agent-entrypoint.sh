#!/usr/bin/env bash
# Starts the agent's SSH server (setup-sshd, from the base image) once three things are ready:
#   1. the Docker socket: the jenkins user joins the group that owns it;
#   2. the SSH host key from the keys volume, so the controller can check it is talking to this
#      agent (it holds the matching public key), and the key the controller signs in with;
#   3. the work and cache folders (Docker volumes), owned by the jenkins user, with Maven's
#      folder (~/.m2: the wrapper's Maven and the downloaded packages) and npm's cache in the
#      cache volume, so they outlive the container.
# Without the socket or the keys it stops, and Docker starts it again (restart policy): an agent
# that cannot run Docker must not take builds.
set -euo pipefail

keys=/etc/microlift-keys
socket=/var/run/docker.sock

[[ -S "$socket" ]] || { echo "missing the Docker socket $socket" >&2; exit 1; }
gid="$(stat -c %g "$socket")"
group="$(getent group "$gid" | cut -d: -f1 || true)"
if [[ -z "$group" ]]; then
  groupadd --gid "$gid" docker-host
  group=docker-host
fi
usermod --append --groups "$group" jenkins

for file in host_ed25519_key agent_ed25519.pub; do
  [[ -s "$keys/$file" ]] || { echo "missing $keys/$file: run ci/local/up.sh" >&2; exit 1; }
done
install -m 600 "$keys/host_ed25519_key" /etc/ssh/ssh_host_ed25519_key
ssh-keygen -y -f /etc/ssh/ssh_host_ed25519_key > /etc/ssh/ssh_host_ed25519_key.pub

for folder in "${MICROLIFT_WORKSPACE:?}" "${MICROLIFT_CACHE:?}" "$MICROLIFT_CACHE/m2" "$MICROLIFT_CACHE/npm"; do
  mkdir -p "$folder"
  chown jenkins:jenkins "$folder"
done
ln -sfn "$MICROLIFT_CACHE/m2" /home/jenkins/.m2

exec setup-sshd "$(cat "$keys/agent_ed25519.pub")"
