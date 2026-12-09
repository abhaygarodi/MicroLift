# MemoryNearlyFull

- **Severity:** warning
- **Fires when:** a service's Java heap has been more than 90% full for 10 minutes.

## What it means

The service is close to stopping with `OutOfMemoryError`, or being killed by Kubernetes for
going over its memory limit. Before that it slows down, because garbage collection runs
constantly.

The heap is 75% of the container's memory limit (`JAVA_TOOL_OPTIONS` in
`backend/Dockerfile`), so the limit in the Helm values is what decides it.

## Check

1. Services dashboard, "Heap used": rising steadily since the last start (a leak), or jumped
   with traffic (too small for the load)?
2. "Garbage collection pauses": a high share means the service spends its time collecting.
3. Pod events: `kubectl -n <ns> describe pod <pod>` shows `OOMKilled` if it already happened.

## Fix

- **Too small for the load:** raise `resources.limits.memory` (and requests) in the service's
  values in the GitOps repository, or add replicas.
- **Leak (rises without falling, whatever the traffic):** restart it to buy time
  (`kubectl rollout restart`), then take a heap dump on staging and find what grows.

## Done when

Heap use stays well under 90% for an hour after the change.
