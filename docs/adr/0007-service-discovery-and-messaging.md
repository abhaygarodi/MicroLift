# 0007 - Kubernetes discovery, RabbitMQ for events

**Status:** Accepted | **Date:** 2026-11-27

## Context
Version 1 used Eureka for discovery and one synchronous Feign call between services, with no
timeouts. The discovery locator of the gateway exposed every service under its own name,
bypassing the declared routes.

## Decision
- Remove Eureka. Services find each other through Kubernetes Services and DNS; the gateway
  uses explicit routes only.
- Replace Feign with the Spring `RestClient` and Resilience4j timeouts for the few remaining
  synchronous calls.
- RabbitMQ carries domain events (`donation.captured`, `campaign.*`, `user.kyc.*`,
  `payout.*`) on one topic exchange, with a quorum queue and a dead-letter queue per consumer.
  Events carry identifiers, not personal data.
- Redis holds rate limits, login throttling, the token denylist and idempotency keys.

## Consequences
One fewer service to run. Anything in Redis can be lost without losing business data.
