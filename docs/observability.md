# Monitoring: metrics, logs, traces and alerts

Every backend service reports **metrics**, writes **JSON log lines**, and sends **traces**
of the requests and events it handles. Prometheus reads the metrics and raises **alerts**,
which Alertmanager sends to people; Grafana shows all three side by side. The design and
its trade-offs are in [ADR 0014](adr/0014-monitoring-logs-traces-and-alerts.md); what to do
when an alert fires is in the [runbooks](runbooks/README.md).

```
 services ──metrics (port 9464)──▶ Prometheus ──alerts──▶ Alertmanager ──▶ email (Mailpit) / Slack
    │                                  │
    ├──JSON logs (stdout)──▶ Alloy ──▶ Loki ──┐
    │                                          ├──▶ Grafana: dashboards, logs ⇄ traces
    └──traces (OTLP)───────────────▶ Jaeger ──┘
```

## On your machine

`docker compose up -d` starts the monitoring with the rest of the stack. Every page is open
to this computer only.

| What | Where |
|---|---|
| Dashboards, logs, traces (Grafana) | http://localhost:3001, user `admin`; the password is `GRAFANA_ADMIN_PASSWORD` in `.env`, or `admin` with a prompt to change it |
| Metrics and alert rules (Prometheus) | http://localhost:9090, its Alerts and Targets pages |
| Alerts sent and silenced (Alertmanager) | http://localhost:9093 |
| Traces (Jaeger) | http://localhost:16686 |
| Alert emails | Mailpit, http://localhost:8025, addressed to `alerts@microlift.local` |

The monitoring adds about 0.8 GB of memory to the stack. The ports can be changed in `.env`
(`GRAFANA_PORT`, `PROMETHEUS_PORT`, `ALERTMANAGER_PORT`, `JAEGER_UI_PORT`). Configuration
lives in [deploy/observability](../deploy/observability), one folder per component.

## Metrics

Each service answers `/actuator/prometheus` on its **management port, 9464**, which no
gateway route and no load balancer leads to. Its health details (`/actuator/health`) are
there too. The main port serves only `/livez` and `/readyz` for the probes, and answers
404 for anything under `/actuator`.

Every metric carries `application` (the service's name); Prometheus adds `service` from
the address it read it from. The standard ones come from Spring Boot: requests by endpoint
and status, with histograms so percentiles can be computed across instances; JVM memory,
garbage collection and threads; database connection pool; RabbitMQ listeners. RabbitMQ's
own metrics, including the depth of every queue, come from its Prometheus plugin
(port 15692).

The donation service adds the business metrics:

| Metric | Type | Meaning |
|---|---|---|
| `microlift_donations_total{event}` | counter | Donations `started`, then `captured`, `failed`, `abandoned` (closed unpaid by the pending-donation job), `refunded`. Counted after the change is committed |
| `microlift_payment_webhooks_total{outcome}` | counter | Notifications from the payment provider: `applied`, `duplicate`, `ignored`, `rejected` (bad signature), `invalid`, `error` |
| `microlift_payment_mismatches_total` | counter | Payments reported for one of our orders that do not match its donation |
| `microlift_outbox_pending` | gauge | Events saved but not yet handed to the broker |
| `microlift_outbox_oldest_age_seconds` | gauge | How long the oldest of them has waited (0 when none waits) |
| `microlift_donations_pending_stale` | gauge | Donations still pending 90 minutes after they started |
| `microlift_reconciliation_last_age_seconds` | gauge | Time since the last reconciliation run finished |
| `microlift_reconciliation_last_discrepancies` | gauge | What that run found wrong |
| `microlift_reconciliation_last_checks_failed` | gauge | Comparisons that run could not make |

The gauges are read from the database every 30 seconds, so with Prometheus reading every
15 seconds a value can be up to 45 seconds old. Until their first reading they have no
value (NaN). No metric carries a person's data: no names, emails, amounts or IDs as labels.

## Alerts

The rules are in
[prometheus/rules/alerts.yml](../deploy/observability/prometheus/rules/alerts.yml), with unit
tests next to them in `prometheus/tests`. **Critical** means money or the whole site is
affected now; **warning** means a person should look today.

| Alert | Severity | Fires when | Runbook |
|---|---|---|---|
| ServiceDown | critical | A service has not answered Prometheus for 1 minute | [service-down](runbooks/service-down.md) |
| MessageBrokerDown | critical | RabbitMQ has not answered for 1 minute | [message-broker-down](runbooks/message-broker-down.md) |
| HighErrorRate | warning | Over 5% of a service's requests end in 5xx for 5 minutes | [high-error-rate](runbooks/high-error-rate.md) |
| SlowResponses | warning | The 95th percentile is over 1 second for 10 minutes | [slow-responses](runbooks/slow-responses.md) |
| MemoryNearlyFull | warning | The heap is over 90% full for 10 minutes | [memory-nearly-full](runbooks/memory-nearly-full.md) |
| MonitoringComponentDown | warning | Alertmanager, Loki, Alloy, Jaeger or Grafana has not answered for 5 minutes | [monitoring-component-down](runbooks/monitoring-component-down.md) |
| PaymentFailureRateHigh | warning | Over 25% of payments failed in 30 minutes, with at least 5 payments | [payment-failure-rate-high](runbooks/payment-failure-rate-high.md) |
| PaymentWebhooksFailing | warning | A notification was rejected, unreadable or failed in the last 15 minutes | [payment-webhooks-failing](runbooks/payment-webhooks-failing.md) |
| PaymentDoesNotMatchDonation | critical | A payment did not match its donation in the last hour | [payment-does-not-match-donation](runbooks/payment-does-not-match-donation.md) |
| DonationsStuckPending | warning | Donations pending over 90 minutes, for 15 minutes | [donations-stuck-pending](runbooks/donations-stuck-pending.md) |
| EventsNotDelivered | critical | An event has waited over 2 minutes for the broker, for 3 minutes | [events-not-delivered](runbooks/events-not-delivered.md) |
| DeadLetters | warning | A dead-letter queue holds a message | [dead-letters](runbooks/dead-letters.md) |
| ReconciliationFoundDiscrepancies | critical | The last reconciliation found a discrepancy | [reconciliation](runbooks/reconciliation.md) |
| ReconciliationIncomplete | warning | The last reconciliation could not make a comparison | [reconciliation](runbooks/reconciliation.md) |
| ReconciliationOverdue | warning | No reconciliation finished for 26 hours (or none since a start 26 hours ago) | [reconciliation](runbooks/reconciliation.md) |

**Notifications.** Alertmanager groups alerts by name and by what they are about (service,
queue, notification outcome), waits 30 seconds to gather a group (10 for critical ones),
and repeats an unresolved alert every 4 hours (every hour if critical). It sends a
"RESOLVED" message when an alert clears. While RabbitMQ is down, EventsNotDelivered is
held back: it is the same problem, and one message about the cause is enough.

Locally every alert is an email to `alerts@microlift.local`, caught by Mailpit. For Slack,
add a `slack_configs` receiver in
[alertmanager.yml](../deploy/observability/alertmanager/alertmanager.yml) (an example is in
the file) and give it the webhook address as a file (`api_url_file`), never in the
configuration itself.

## Dashboards

Grafana opens on **MicroLift: services**. Both dashboards are in the "MicroLift" folder,
loaded from [grafana/dashboards](../deploy/observability/grafana/dashboards); change them in
the repository, because changes made in Grafana are not kept.

- **MicroLift: services**: services up, request rate, 5xx share, 95th percentile, firing
  alerts; requests, errors and response times by service and endpoint; heap, CPU, garbage
  collection, database connections, threads, queue depths; recent warnings and errors.
  Filter by service at the top.
- **MicroLift: donations and payments**: donations by outcome and the failure rate;
  notifications by outcome; payments not matching, stuck donations, events waiting, dead
  letters; the last reconciliation; the donation service's warnings and errors.

## Logs

The services write one JSON object per line to standard output (Elastic Common Schema:
`LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`). Locally, Alloy reads every container's output
through the Docker socket and sends it to Loki, which keeps it for 7 days.

- Labels: `service` (the compose service) and, for the backend services, `level`.
- Each line keeps the request's trace ID beside it (`trace_id`, structured metadata), and
  Grafana turns it into a link to the trace.
- In Grafana, Explore, data source Loki:

```logql
{service="donation-service", level=~"WARN|ERROR"}
{service=~".+-service"} |= "Reconciliation run"
{service="auth-service"} | json | log_logger =~ ".*LoginAttemptService"
```

Request and response bodies are never logged, so passwords, document contents and card
details cannot reach the logs.

## Traces

The services trace with Micrometer and OpenTelemetry and send the traces over OTLP to
Jaeger (`MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT`). A trace follows a request
through the gateway and the services it calls. Events are traced **across RabbitMQ**: the
message carries its trace, so sending `donation.captured`, adding it to the campaign's
total and emailing the receipt are one trace over three services. The request that
captured the donation is a trace of its own, because events leave through the outbox a
moment later.

- **Sampling:** every request locally; `TRACING_SAMPLING_PROBABILITY` (0 to 1) sets the share.
- **Left out on purpose:** health checks and metric reads, the scheduled jobs (the outbox is
  checked every second), and Spring Security's internal steps.
- **Retention:** locally Jaeger keeps the last 20,000 traces in memory; they are gone after
  a restart.

**From a log line to its trace:** open the line in Grafana and choose "Open the trace".
**From a trace to its logs:** in a trace in Grafana, each span has a "Logs for this span"
link. **From a chart to a request:** the latency histograms carry example trace IDs
(exemplars), shown as dots on time-series panels when "Exemplars" is turned on for the
query.

**Search for traces in Jaeger's own page** (http://localhost:16686), not in Grafana.
Jaeger 2.21 removed the query API that Grafana's Jaeger data source still uses for search,
so in Grafana only opening a trace by its ID works, which is what the links above use.
The data source's "Test" button shows an error for the same reason. The usual workaround,
pinning Jaeger 2.20, was rejected: that release has 37 known fixable HIGH vulnerabilities
against 13 in 2.23. Revisit when Grafana's data source moves to Jaeger's API v3
([grafana/grafana-jaeger-datasource#87](https://github.com/grafana/grafana-jaeger-datasource/issues/87)).

## Things that are normal on a developer machine

- **ServiceDown at start or rebuild.** A service being recreated or still starting is
  really unreachable for a minute or more; the alert fires and a "RESOLVED" email follows.
- **ReconciliationFoundDiscrepancies with `PAYMENT_GATEWAY=fake`.** The stand-in provider
  keeps its payments in memory. After the donation service restarts, the next run reports
  every earlier test payment as missing at the provider (`PROVIDER_MISMATCH`) for 48 hours.
  It cannot happen with Razorpay.
- **DonationsStuckPending after switching payment mode.** Donations started in one mode
  cannot be looked up in the other. See the
  [runbook](runbooks/donations-stuck-pending.md).
- **The Docker socket.** Alloy reads the logs through it, which gives it control of Docker.
  It runs as its own non-root user with only group access to the socket, publishes no port,
  and is for a developer machine only. In Kubernetes, logs are read through the Kubernetes
  API instead.

## Fault drills

Each drill injects a fault into the running stack and checks that the alert fires, the
email arrives, and the "RESOLVED" email follows once the fault is removed. Results on
2026-12-09, Docker Desktop with 8 GB:

| Drill | How | Alert and email | Other checks |
|---|---|---|---|
| Forged payment notification | Two `POST /api/v1/webhooks/razorpay` with a wrong signature | Refused with 401; PaymentWebhooksFailing (`outcome=rejected`) raised 11 s later, emailed 44 s after the request; "RESOLVED" about 20 minutes later, once the 15-minute window had passed | The email names the outcome and links the runbook and the query |
| A service stops | `docker compose stop media-service` | ServiceDown raised after 72 s, emailed after 85 s; "RESOLVED" 5 minutes after it was started again (Alertmanager's group interval) | |
| The broker stops while a donation is paid | `docker compose stop rabbitmq`, then a donation paid in fake mode | MessageBrokerDown emailed after about 90 s. EventsNotDelivered fired in Prometheus 6 minutes after the payment and was **held back** by Alertmanager (no email) | The event waited in the outbox (`microlift_outbox_oldest_age_seconds` up to about 400 s). After `docker compose start rabbitmq` it was sent within 28 s and the campaign total rose by exactly the donation; no message in any queue or dead-letter queue |

The drills and the smoke run also found four problems, now fixed:
- The first Redis connection after a start could take more than the 500 ms allowed, and
  the request then went through without its rate limit, login lockout or token check. The
  gateway and the auth service now connect while they start, and allow 2 seconds.
- The memory alert counted heap parts that have no limit (reported as -1).
- ReconciliationOverdue could never fire on an installation where no run had ever finished.
- SlowResponses went pending during the smoke run. The list of open campaigns took 0.7 to
  1.2 seconds because each campaign in it cost one more query for its documents (109
  queries for 101 campaigns). The documents of a whole list are now read in one query, and
  a test counts the queries.

## In Kubernetes (Phase 8)

The chart already exposes the management port (`metrics.port`, default 9464) as a named
container port, and its NetworkPolicy admits it only from the namespaces listed in
`metrics.allowFromNamespaces` (the monitoring namespace). Planned for the cluster: the same
rules and dashboards on a Prometheus run by the Prometheus Operator, Alloy as a DaemonSet,
Loki and Jaeger with object storage in S3, Alertmanager to Slack, and CloudWatch alarms for
the managed services (RDS, ElastiCache, Amazon MQ).
