# HighErrorRate

- **Severity:** warning
- **Fires when:** more than 5% of a service's requests over 5 minutes end in a server error
  (HTTP 5xx), and it is handling more than a trickle of requests.

## What it means

Something inside the service is failing: a dependency it calls, a bug, or a database that
refuses work. Client errors (4xx: wrong password, missing permission, invalid input) are
not counted.

## Check

1. Services dashboard, panel "Server errors (5xx) per second": which endpoints?
2. Its error log lines, in Grafana Explore (Loki):
   `{service="<service>", level="ERROR"}`. Open one and follow its trace to Jaeger to see
   which call inside the request failed.
3. Did it start with a deploy? Compare the time with the last image change in the GitOps
   repository (or `kubectl rollout history`).
4. Is a dependency down? Look for [ServiceDown](service-down.md) or
   [MessageBrokerDown](message-broker-down.md) at the same time; check MySQL and Redis.

## Fix

- **A new release:** roll back (revert the image tag in the GitOps repository), then
  investigate on staging.
- **A dependency:** fix the dependency; the errors stop by themselves.
- **One endpoint, one kind of input:** a bug. Reproduce it from the trace and the log line,
  fix it with a test.

## Done when

The error share stays under 1% for 15 minutes and the alert resolves.
