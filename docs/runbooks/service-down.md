# ServiceDown

- **Severity:** critical
- **Fires when:** Prometheus has not been able to read a backend service's metrics
  (`up{job="microlift"} == 0`) for 1 minute.

## What it means

The service named in the alert is stopped, restarting, or not answering. What users notice
depends on which one:

| Service | What stops working |
|---|---|
| api-gateway | Everything: the web app cannot reach any service |
| auth-service | Signing in, registration, token renewal. Signed-in users keep working until their access token expires (15 minutes) |
| campaign-service | Browsing and managing campaigns; donation totals stop updating (events wait in the queue, nothing is lost) |
| donation-service | Donating, payouts, payment notifications (Razorpay retries them), the nightly reconciliation |
| media-service | Uploads and showing pictures and documents |

Locally, starting or rebuilding the stack can raise this for services that are still
starting. It clears by itself once they are up, and a "RESOLVED" email follows.

## Check

1. Is it running? `docker compose ps` / `kubectl -n <ns> get pods`. Look for restarts,
   `CrashLoopBackOff`, `OOMKilled` (`kubectl describe pod`).
2. Its last log lines: `docker compose logs --tail 100 <service>`. Startup failures name
   their cause in the last few lines: a database that cannot be reached, a missing setting
   or secret, a failed database migration.
3. Its readiness, from inside the network: `GET http://<service>:<port>/readyz`.

## Fix

- **Crashed or killed for memory:** restart it, then see
  [memory-nearly-full](memory-nearly-full.md) about why.
- **Cannot reach the database:** check MySQL (`docker compose ps mysql`; in AWS, the RDS
  console). The service recovers by itself when the database is back.
- **Missing setting or secret after a deploy:** the log names it. Fix the value (Secrets
  Manager in AWS, `.env` locally) and restart. If a new release caused it, roll back: in
  production, revert the image tag in the GitOps repository; Argo CD applies it.
- **Failed migration:** do not delete rows to make it pass. Roll back to the previous image
  and fix the migration in a new version.

## Done when

The alert resolves, the service's `/readyz` answers `UP`, and the Services dashboard shows
its requests again.
