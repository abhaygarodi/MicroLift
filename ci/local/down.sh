#!/usr/bin/env bash
# Stops local CI and frees its memory. Everything is kept (builds, SonarQube's analyses,
# Nexus' images and packages); ci/local/up.sh starts it again.
# To delete it all instead: docker compose -f ci/local/compose.yaml down --volumes, then delete
# ci/local/.env. The next up.sh starts from scratch.
source "$(dirname "$0")/../scripts/tools.sh"

docker compose -f "$(host_path "$REPO_ROOT/ci/local/compose.yaml")" stop
