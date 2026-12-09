# Load test

`load.js` is a [k6](https://grafana.com/docs/k6/) script that runs two kinds of traffic at the
same time, through the API gateway, after a warm-up:

| Scenario | What one iteration is | Default rate |
|---|---|---|
| `warmup` | First, for 1 minute: page views, and every tenth iteration a donation. Its requests are tagged `warmup` and count towards no threshold, because a Java service that has just started is slow until it has compiled its code | 30 per second |
| `browse` | One page view as a visitor: the open campaigns (a page of 20), a campaign, a category, or the platform figures, in turn | 100 per second |
| `donate` | One donation of ₹100 by a signed-in donor: order, payment at the stand-in provider, confirmation | 5 per second |

Before the traffic starts, `setup()` registers fresh donors and picks up to 10 open campaigns
with room for their share of the run's donations, so none of them is completed (and closed)
halfway.

After the traffic, `teardown()` checks the money: for each of those campaigns, the total must
equal what it had before plus the donations its donors' histories show as captured. The
totals follow the donations through the message broker, so it waits up to a minute for them.

## Pass or fail

| Threshold | Limit | Where it comes from |
|---|---|---|
| Page views, 95th percentile: all of them, and each kind of page | under 300 ms | Plan: browse p95 < 300 ms |
| Order creation, 95th percentile | under 800 ms | Plan: order creation p95 < 800 ms |
| Failed requests, each scenario | under 0.1% | Plan: errors < 0.1% |
| Failed checks, each scenario | under 0.1% | |
| Campaign totals that do not match | none | Plan: totals match after the run |

The runner then checks that the run left nothing behind: no event waiting in the outbox, no
message waiting in a queue, and no new message in a dead-letter queue (plan: queues drained).

The plan's target is 200 requests per second on staging. These limits get revisited once the
expected peak traffic is known.

## Running it on this machine

```bash
PAYMENT_GATEWAY=fake docker compose up -d --wait donation-service   # no money moves
ci/scripts/load-test.sh
DURATION=5m BROWSE_RATE=200 DONATE_RATE=10 ci/scripts/load-test.sh   # heavier
WARMUP=3m ci/scripts/load-test.sh                                     # right after starting the stack
docker compose up -d --wait donation-service                          # back to the .env setting
```

k6 runs from its Docker image (pinned by digest in `ci/scripts/tools.sh`) on the stack's
network, so nothing needs installing. The script stops at once if the donation service is not
using the stand-in provider.

Every virtual user comes from the same address, and the gateway counts visitors (and sign-ups)
by address: at the normal limits the run would mostly measure `429 Too Many Requests`. The
runner therefore restarts the gateway with very high limits for the run and puts the normal
ones back when it ends, even if it fails. The limits themselves are tested by
`GatewaySecurityIT` and the smoke test.

Everything shares one machine here (services, MySQL, RabbitMQ, the monitoring stack and k6
itself), so the numbers say more about this machine than about production. They are useful to
compare one change with another on the same machine.

## Running it against staging

Point `BASE_URL` at the staging gateway and run k6 from a machine near it. Staging needs the
stand-in provider (or Razorpay test keys with a checkout that k6 can drive), a gateway that
trusts the load runner's address or has raised limits for the run, and email going to a
sink rather than SES, because the run registers donors at `@load.example` addresses. Check
the outbox and dead-letter alerts in Grafana after the run instead of the local checks.

## Results on the development machine (2026-12-09)

Docker Desktop with 8 CPUs and 7.5 GiB, running all 17 containers of the stack (monitoring
included) and k6 itself. Each run: 1 minute of warm-up at 30 requests a second, then 2
minutes measured.

| Measured rate | Page views p95 | Order creation p95 | Failed requests | Totals match, nothing left behind | Result |
|---|---|---|---|---|---|
| 60 page views/s + 3 donations/s | 31 ms | 77 ms | 0 | yes (541 donations) | pass |
| 100 page views/s + 5 donations/s | 67 ms (58–75 ms per kind of page) | 140 ms | 0 of 13,803 | yes (781 donations) | pass |
| 200 page views/s + 10 donations/s | 2.44 s | 3.5 s | 2 of 26,609 (timed out after 60 s) | yes (1,316 donations) | fail: the machine is saturated |

What the runs showed:

- **Warm-up matters.** Without one, the same 100/s run measured 2.67 s for page views: the
  gateway had just been restarted, and its JIT compiler took most of its CPU (a flight
  recording showed 2 minutes 44 seconds of compilation in 150 seconds). A run right after
  the campaign service had also been restarted measured 461 ms. A newly started service
  is slow for its first minute or two of traffic, which matters for deployments as well:
  see "Follow-ups" below.
- **At 100/s the stack has room.** The gateway used 1.5 to 2 CPUs, the campaign service
  0.6 to 1.2, MySQL 0.5 to 0.7. At 200/s every CPU of the machine was busy, k6 ran out of
  its 300 virtual users, and 3,081 planned page views were never sent.
- **Money stays right under any load.** Every run, including the saturated one, ended with
  each campaign's total equal to its captured donations, no event waiting in the outbox,
  no message waiting in a queue and nothing in a dead-letter queue.
- **Tracing every request is not the bottleneck.** The 100/s run with 10% of requests
  traced at the gateway measured 86 ms, within the spread between runs.
- **Two requests hung at 200/s** until k6 gave up after 60 seconds (one order, one payment
  at the stand-in provider). Neither left a trace longer than 4 seconds or a log line, so
  the requests probably waited before the gateway took them. Not explained yet.

Follow-ups:

- Give the gateway a response timeout for the services behind it, so a stuck request is
  answered with an error rather than held open.
- Before production, warm a new instance before it takes traffic (or start it from a
  class-data / AOT cache), so a deployment does not slow requests down for a minute.
- Run this test against staging, where each service has its own resources, for the
  numbers that count (plan target: 200 requests a second).
