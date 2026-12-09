# Helm chart

One chart, [`microlift-service`](microlift-service/), deploys every MicroLift service: the API
gateway, the four backend services and the web app. Why one chart and why these defaults:
[ADR 0012](../../docs/adr/0012-container-images-and-helm-chart.md).

## Values, in layers

| Layer | File | Holds |
|---|---|---|
| Chart defaults | [`microlift-service/values.yaml`](microlift-service/values.yaml) | Security settings, probes, sizes, every key explained |
| The service | [`services/<service>.yaml`](services/) | Port, settings that are the same everywhere, the names of its secret settings, who may call it |
| The environment | `microlift-gitops` repository (Phase 8) | Addresses (database, Redis, RabbitMQ, mail, storage), sizes, load balancer, IAM role |
| The release | `--set image.tag=<commit>` | Written by the pipeline |

[`values.schema.json`](microlift-service/values.schema.json) checks the merged values: an
unknown or misspelt key, an image tagged `latest`, `runAsNonRoot: false` or a privileged
container is refused before anything reaches the cluster. `env` is a map, so an environment
changes one setting without repeating the others, or removes one by setting it to `null`.

Each service file starts with a comment listing what its environment must add.

## Installing a service

Argo CD does this from the `microlift-gitops` repository (Phase 8). By hand:

```bash
helm upgrade --install auth-service deploy/helm/microlift-service \
  --namespace microlift \
  -f deploy/helm/services/auth-service.yaml \
  -f <environment>/auth-service.yaml \
  --set image.tag=<commit>
```

The release name is the service name. Other services reach it at
`http://<service>:<port>` (for example `http://auth-service:8081`), the same address as in
`compose.yaml`, so the service files hold no environment-specific addresses.

## Secrets

The chart never holds a secret value. Each service lists its secret settings under
`secretEnv.keys`; they are read from the Kubernetes Secret `<service>-secrets`, one key per
variable. In AWS, External Secrets writes those Secrets from AWS Secrets Manager (Phase 8).
A pod does not start while a key it needs is missing; keys marked `optional` may be absent.

| Service | Secret settings |
|---|---|
| api-gateway | `REDIS_PASSWORD` (optional) |
| auth-service | `SPRING_DATASOURCE_PASSWORD`, `JWT_PRIVATE_KEY`, `RABBITMQ_PASSWORD`; optional: `REDIS_PASSWORD`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MICROLIFT_BOOTSTRAP_ADMIN_EMAIL`, `MICROLIFT_BOOTSTRAP_ADMIN_PASSWORD` |
| campaign-service | `SPRING_DATASOURCE_PASSWORD`, `RABBITMQ_PASSWORD` |
| donation-service | `SPRING_DATASOURCE_PASSWORD`, `RABBITMQ_PASSWORD`, `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET` |
| media-service | `SPRING_DATASOURCE_PASSWORD` (S3 is reached with the service account's IAM role, not keys) |
| web | none |

## What every pod gets

- Runs as user and group 10001, never root (`runAsNonRoot`), with every Linux capability
  dropped, no privilege escalation and the runtime's default seccomp profile.
- A read-only file system, except empty folders for `/tmp` (and `/app/.next/cache` for the
  web app), each with a size limit.
- No Kubernetes API token and no service-link variables.
- Startup, liveness and readiness probes: Spring Boot's `/livez` and `/readyz` on the
  service's own port, the web app's `/healthz`. A pod gets requests only when ready, and is
  restarted only when its own process is stuck.
- A management port (`management`, 9464) on each backend service, for Actuator's full
  health report and the metrics Prometheus reads (`/actuator/prometheus`). No Service or load
  balancer leads to it.
  - Only the namespaces in `metrics.allowFromNamespaces` may connect to it.
  - They reach that port alone, not the service's own port.
- Rolling releases that start a new pod before stopping an old one; when stopped, a pod keeps
  serving for 10 seconds while the load balancer lets go of it, then finishes its requests.
- A PodDisruptionBudget (one pod at a time during node maintenance) and spreading over zones
  and nodes.
- A NetworkPolicy that refuses every incoming connection except:
  - from the callers listed in the service file;
  - per environment, from the load balancer's address range;
  - Prometheus, on the management port.

| Service | Accepts connections from |
|---|---|
| api-gateway | web; the load balancer (set per environment) |
| auth-service | api-gateway, campaign-service, donation-service, media-service |
| campaign-service | api-gateway, donation-service |
| donation-service | api-gateway |
| media-service | api-gateway, auth-service, campaign-service |
| web | the load balancer (set per environment) |

The same restrictions apply in `compose.yaml` (read-only file system, no capabilities, no
privilege escalation), so the local stack, the live checks and the browser tests run under
them too.

## Checks

```bash
ci/scripts/check-chart.sh
```

Lints the chart with every service's values (`helm lint --strict`, which applies the schema),
renders each service, validates the result against the Kubernetes API schema (kubeconform,
strict) and runs Trivy's misconfiguration checks on it and on both Dockerfiles. It fails on
any error and on any HIGH or CRITICAL finding. The rendered objects are kept in
`build/ci/chart/` for review. [`check-values.yaml`](check-values.yaml) and
[`check-values-public.yaml`](check-values-public.yaml) stand in for an environment.
The pipeline runs the same script: [docs/ci/pipeline.md](../../docs/ci/pipeline.md).

## Trying it in a cluster on your machine

```bash
for s in api-gateway auth-service campaign-service donation-service media-service web; do
  ci/scripts/build-image.sh $s local; done
deploy/helm/local-cluster/up.sh        # about 5 minutes
python tests/smoke/live_check.py       # and: cd tests/e2e && npm test
deploy/helm/local-cluster/down.sh
```

[`up.sh`](local-cluster/up.sh) starts a throwaway Kubernetes 1.35 cluster (k3s in Docker),
loads the six images and installs every service with this chart, the same way an
environment does. Its namespace enforces the **restricted** Pod Security Standard, and k3s
enforces NetworkPolicies. MySQL, Redis, RabbitMQ, storage and Mailpit are the compose
stack's; the services' compose containers are stopped, and the web app and the gateway are
forwarded to `localhost:3000` and `:8080`, so the live checks and browser tests run against
the cluster unchanged. The environment's values are in
[`local-cluster/values`](local-cluster/values/) (fake payments, API documentation on); the
Secrets are written from `.env` straight into the cluster.

Checked this way on 2026-12-08:

| Check | Result |
|---|---|
| Install of all six releases | Admitted under the restricted Pod Security Standard, no warnings; all ready, no restarts |
| Inside a pod | User 10001, read-only file system, no capabilities, seccomp on, no Kubernetes token |
| NetworkPolicies | web → api-gateway open; web → donation-service, web → auth-service, campaign-service → donation-service blocked; api-gateway → donation-service, donation-service → campaign-service, media-service → auth-service open |
| `helm upgrade` of five services | Each new pod ready before the old one stopped; old pods stopped in about 15 s (10 s delay, then Spring's graceful shutdown) |
| Live checks | 156 of 156 |
| Browser journeys | 9 of 9 |
| Memory in use after the tests | 75 MiB (web) to 392 MiB (auth-service), against limits of 384 and 768 MiB |

## Not covered yet

- Outgoing connections are not limited by the NetworkPolicy; AWS security groups limit what
  the nodes can reach (Phase 8).
- The load balancer, External Secrets, IAM roles for the media service and autoscaling with
  real load are checked on EKS (Phase 8).
- No metrics port or scrape settings yet; they come with Prometheus (Phase 9).
