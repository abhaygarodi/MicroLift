# Runbooks

One page per alert: what it means, what to check first, and how to put it right. Every alert
links to its page (`runbook_url`), so the email or Slack message that reports it leads here.
The alert rules are in
[deploy/observability/prometheus/rules/alerts.yml](../../deploy/observability/prometheus/rules/alerts.yml);
how monitoring is put together is in [docs/observability.md](../observability.md).

| Alert | Severity | Page |
|---|---|---|
| ServiceDown | critical | [service-down](service-down.md) |
| MessageBrokerDown | critical | [message-broker-down](message-broker-down.md) |
| HighErrorRate | warning | [high-error-rate](high-error-rate.md) |
| SlowResponses | warning | [slow-responses](slow-responses.md) |
| MemoryNearlyFull | warning | [memory-nearly-full](memory-nearly-full.md) |
| MonitoringComponentDown | warning | [monitoring-component-down](monitoring-component-down.md) |
| PaymentFailureRateHigh | warning | [payment-failure-rate-high](payment-failure-rate-high.md) |
| PaymentWebhooksFailing | warning | [payment-webhooks-failing](payment-webhooks-failing.md) |
| PaymentDoesNotMatchDonation | critical | [payment-does-not-match-donation](payment-does-not-match-donation.md) |
| DonationsStuckPending | warning | [donations-stuck-pending](donations-stuck-pending.md) |
| EventsNotDelivered | critical | [events-not-delivered](events-not-delivered.md) |
| DeadLetters | warning | [dead-letters](dead-letters.md) |
| ReconciliationFoundDiscrepancies, ReconciliationIncomplete, ReconciliationOverdue | critical, warning, warning | [reconciliation](reconciliation.md) |

**Critical** means money, or the whole site, is affected now: look at once. **Warning** means
something is degrading or a person needs to look today.

## Commands used on these pages

Locally (from the repository root):

```sh
docker compose ps                                   # what is running and healthy
docker compose logs --since 15m donation-service    # a service's recent log
docker compose restart donation-service
```

In Kubernetes (`<ns>` is the application's namespace):

```sh
kubectl -n <ns> get pods
kubectl -n <ns> describe pod <pod>                  # events: OOMKilled, failed probes, image pulls
kubectl -n <ns> logs deploy/donation-service --since=15m
kubectl -n <ns> rollout restart deploy/donation-service
```

Logs are easier to read in Grafana (Explore, data source Loki):
`{service="donation-service", level=~"WARN|ERROR"}`. Opening a line shows its trace.

## After an incident

When a critical alert has fired, write down what happened, how long it lasted, what was
done and what will stop it happening again, while it is fresh. Blame no one; fix the system.
