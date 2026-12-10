#!/usr/bin/env bash
# Copies the downloads this machine already has into local CI's cache (the Docker volume
# microlift-ci-cache), so the agent's first build does not fetch them again over the network:
#   - Maven's packages (~/.m2/repository) and the Maven wrapper's Maven (~/.m2/wrapper);
#   - from npm's cache (npm config get cache), only the packages named in the project's lock
#     files (web, tests/e2e). npm's cache is shared by every project on the machine and can
#     be many GB; npm ci finds a package in its cache by the hash in the lock file, so those
#     files are all it needs.
# Optional: worth it on a slow connection (a first build downloads several hundred MB).
# Copies only add to the cache and skip files already there; run it again at any time.
# npm checks every package against the lock file's hash when it reads it. Maven checks the
# checksums of what it downloads, not of what is already in its repository, so the CI build
# trusts what this machine downloaded.
# Usage: ci/local/seed-caches.sh   (after ci/local/up.sh has created the volume)
source "$(dirname "$0")/../scripts/tools.sh"

m2="$HOME/.m2"
npm_cache="$(npm config get cache 2>/dev/null | tr -d '\r' || true)"
mounts=(-v microlift-ci-cache:/cache -v "$(host_path "$REPO_ROOT"):/repo:ro")
[[ -d "$m2" ]] && mounts+=(-v "$(host_path "$m2"):/from/m2:ro")
[[ -n "$npm_cache" && -d "$npm_cache/_cacache" ]] && mounts+=(-v "$(host_path "$npm_cache/_cacache"):/from/npm:ro")

step "copy Maven's and npm's downloads into microlift-ci-cache"
# The agent's own image does the copying (it has Node.js), so no other image is needed.
# User 1000 is the agent's jenkins user.
docker run --rm --user root --entrypoint sh "${mounts[@]}" microlift/jenkins-agent:local -c '
  set -e
  mkdir -p /cache/m2/repository /cache/m2/wrapper /cache/npm/_cacache
  if [ -d /from/m2/repository ]; then cp -an /from/m2/repository/. /cache/m2/repository/; echo "Maven packages: copied"; fi
  if [ -d /from/m2/wrapper ]; then cp -an /from/m2/wrapper/. /cache/m2/wrapper/; echo "Maven wrapper: copied"; fi
  if [ -d /from/npm ]; then
    node - /repo/web/package-lock.json /repo/tests/e2e/package-lock.json <<"JS"
const fs = require("fs");
const path = require("path");
let copied = 0, present = 0, missing = 0;
const seen = new Set();
for (const lock of process.argv.slice(2)) {
  if (!fs.existsSync(lock)) continue;
  const packages = JSON.parse(fs.readFileSync(lock, "utf8")).packages || {};
  for (const entry of Object.values(packages)) {
    if (!entry.integrity) continue;
    // cacache keeps a file under content-v2/<algorithm>/<hex digest split 2/2/rest>.
    const [algorithm, digest] = entry.integrity.split(" ")[0].split("-");
    const hex = Buffer.from(digest, "base64").toString("hex");
    const file = path.join("content-v2", algorithm, hex.slice(0, 2), hex.slice(2, 4), hex.slice(4));
    if (seen.has(file)) continue;
    seen.add(file);
    const from = path.join("/from/npm", file);
    const to = path.join("/cache/npm/_cacache", file);
    if (fs.existsSync(to)) {
      present++;
    } else if (fs.existsSync(from)) {
      fs.mkdirSync(path.dirname(to), { recursive: true });
      fs.copyFileSync(from, to);
      copied++;
    } else {
      missing++;
    }
  }
}
console.log(`npm packages: ${copied} copied, ${present} already there, ${missing} not on this machine (the build downloads them)`);
JS
  fi
  chown -R 1000:1000 /cache/m2 /cache/npm
  du -sh /cache/m2 /cache/npm'
