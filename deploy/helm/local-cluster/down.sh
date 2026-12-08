#!/usr/bin/env bash
# Removes the throwaway cluster made by up.sh. The compose backing services keep running;
# start the rest of the stack again with: docker compose up -d --wait
source "$(dirname "$0")/../../../ci/scripts/tools.sh"

docker rm -f microlift-k3s >/dev/null 2>&1 && echo "Removed the cluster microlift-k3s" || echo "No cluster to remove"
rm -rf "$REPO_ROOT/build/local-cluster"
