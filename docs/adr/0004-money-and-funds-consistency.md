# 0004 - Money representation and funds consistency

**Status:** Accepted | **Date:** 2026-11-27

## Context
Version 1 stored amounts as `Double` and updated the raised total of a campaign with an
unauthenticated read-modify-write call from the donation service. Concurrent donations
could be lost and totals could be changed by anyone.

## Decision
- Amounts are whole paise: `BIGINT` columns named `*_minor` with a `currency` column, `long`
  in Java, integers in JSON.
- The donation ledger is the source of truth. The raised total of a campaign is a projection.
- A captured donation and an outbox row are written in one transaction. The outbox is
  published to RabbitMQ at least once. The campaign service applies each donation exactly
  once, guarded by a unique key on the donation ID, using an atomic increment.
- A nightly reconciliation compares the ledger, campaign totals and gateway settlements and
  raises an alert on any difference. It reads campaign totals from an internal endpoint
  that takes no token: the run acts for no user, there are no service identities yet, and
  the totals are public figures. If a service ever needs to read something private from
  another without a user, service identities are introduced then.
- A payout belongs to a campaign and is checked, under a row lock, against money actually
  available. Two administrators are involved in approving it.

## Consequences
The raised total can lag a payment by a few seconds; the interface must allow for that.
Duplicate or out-of-order messages are harmless.
