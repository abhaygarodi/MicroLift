# 14. Monitoring, logs, traces and alerts

- Status: Accepted
- Date: 2026-12-09

## Context

MicroLift takes donations. The failures that matter most are quiet ones: a payment
notification refused because a secret changed, an event stuck in the outbox, a campaign
total that no longer matches the ledger. None of them stops the site, so nobody notices
until a donor complains. The plan (Phase 9) asks for Prometheus, Grafana, Alertmanager,
Loki, OpenTelemetry and Jaeger, with business alerts, and a fault drill for each injected
failure.

The services are Spring Boot 4.1 applications; the stack runs locally in Docker Compose on
an 8 GB machine, and later in EKS (Phase 8).

## Decision

**Metrics on a separate management port.** Each service serves `/actuator/prometheus` and
its health details on port 9464, which no gateway route and no load balancer reaches; in
Kubernetes, a NetworkPolicy admits it only from the monitoring namespace. The main port
keeps `/livez` and `/readyz` for the probes. Metric names and labels follow Micrometer's
conventions; every metric carries `application`.

**Business metrics from the donation service.** Counters for what happens to donations and
to payment notifications, incremented after the database commit so a rolled-back change is
never counted. Gauges for the outbox, stuck donations and the last reconciliation, read
from the database every 30 seconds. Counting events where they happen in the code, rather
than reading the database, keeps the counters correct with several instances; reading the
gauges from the database keeps them the same on every instance.

**Alerts on symptoms people care about, each with a runbook.** Fifteen rules: availability
(a service or the broker down, error rate, latency, memory, the monitoring itself) and the
money path (failure rate, refused notifications, mismatching payments, stuck donations,
undelivered events, dead letters, reconciliation). Each has a severity (critical: money or
the site affected now; warning: look today), a description a person can act on, and a
`runbook_url`. The rules have unit tests (`promtool test rules`) run in the pipeline.

**Alertmanager to email locally, Slack in production.** Grouped by what an alert is about,
with resolved messages, and with EventsNotDelivered inhibited while the broker is down,
because one cause should produce one message.

**JSON logs to Loki through Alloy.** The services write Elastic Common Schema JSON to
standard output (Spring Boot's structured logging), so nothing in the application knows
where logs go. Alloy collects them (Promtail is end of life). Only `service` and `level`
are labels; the trace ID is structured metadata, which keeps the number of streams low.

**Traces with Micrometer Tracing and OpenTelemetry, to Jaeger v2 over OTLP.** Spring
Boot's OpenTelemetry starter, so HTTP in and out, and RabbitMQ publish and receive, are
traced without code. Health checks, metric reads, the scheduled jobs and Spring Security's
internal steps are left out, so traces show real work. Sampling is a setting
(`TRACING_SAMPLING_PROBABILITY`), all requests by default.

**Grafana provisioned from the repository.** Data sources with fixed IDs, linked both ways
between logs and traces; two dashboards (services, donations) generated as files and loaded
read-only. A pipeline stage checks every configuration with its own tool, in the versions
compose.yaml runs, and checks every dashboard query parses.

**Pinned images, hardened containers.** Every monitoring image is pinned by digest and runs
read-only, without Linux capabilities, as a non-root user where the image allows it.

## Consequences

- An outage of the broker, a refused payment notification or a stuck event is reported
  within about two minutes, by email locally. The fault drills in
  [docs/observability.md](../observability.md#fault-drills) showed each one.
- Grafana cannot search Jaeger 2.21 and later (its data source still uses the removed query
  API); it opens traces by ID, which is what the links between logs, charts and traces use.
  Search happens in Jaeger's own page. Pinning Jaeger 2.20 would have kept search but
  brought 37 known fixable HIGH vulnerabilities instead of 13.
- The gauges can be up to 45 seconds old, which is why no alert on them waits less than
  a minute.
- Locally, Alloy reads logs through the Docker socket, which gives it control of Docker. It
  runs as a non-root user with group access to the socket, and only on developer machines.
- The monitoring adds about 0.8 GB of memory to the local stack.
- Still to do in the cloud (Phase 8): the Prometheus Operator with these rules, Alloy as a
  DaemonSet, Loki and Jaeger on S3, Slack, and CloudWatch alarms for the managed services.

## Alternatives considered

- **Pushing metrics over OTLP** (the OpenTelemetry starter's default). Rejected: pull keeps
  "is the service up?" as a metric of its own (`up`), and is what Prometheus alerting is
  built around. The OTLP metrics export is switched off.
- **An OpenTelemetry Java agent.** Rejected for now: Spring Boot's own instrumentation
  covers HTTP and RabbitMQ without changing how the image starts, and keeps one set of
  metric names.
- **Promtail** for logs: end of life; Alloy is its replacement.
- **Grafana Tempo** instead of Jaeger: the plan names Jaeger, and Tempo would also need
  object storage locally. Revisit if Grafana's Jaeger search stays broken.
