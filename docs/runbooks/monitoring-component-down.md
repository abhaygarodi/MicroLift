# MonitoringComponentDown

- **Severity:** warning
- **Fires when:** Prometheus has not reached one of the monitoring components for 5 minutes.

## What it means

The application is not affected; what is missing is the view of it:

| Component | What is missing while it is down |
|---|---|
| alertmanager | Alert notifications. Prometheus still evaluates the rules (Grafana's "Firing alerts" shows them), but nobody is told |
| loki | New logs are not stored. Alloy keeps retrying, so a short outage loses little |
| alloy | Logs are not collected. Locally it resumes from where it stopped |
| jaeger | Traces. Locally the last 20,000 traces are kept in memory, so a restart loses them |
| grafana | Dashboards |
| prometheus | Everything, including this alert. Nothing raises an alert about Prometheus itself, so check it is up after any change to it |

## Check

`docker compose ps` / `kubectl get pods` in the monitoring namespace, then the component's
log. Most failures are a configuration error after a change: each component's file is in
`deploy/observability/`, and each has a checker:

```sh
promtool check config prometheus.yml        # in the prom/prometheus image
amtool check-config alertmanager.yml        # in the prom/alertmanager image
loki -config.file=loki.yml -verify-config   # in the grafana/loki image
alloy validate config.alloy                 # in the grafana/alloy image
jaeger validate --config=file:config.yml    # in the jaegertracing/jaeger image
```

## Fix

Fix the configuration and restart the component (`docker compose up -d <component>`). If
its storage is full (Prometheus, Loki), shorten its retention or enlarge the volume.

## Done when

All targets on Prometheus's Targets page (http://localhost:9090/targets) are up.
