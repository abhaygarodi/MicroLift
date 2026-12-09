# DeadLetters

- **Severity:** warning
- **Fires when:** a dead-letter queue (`*.dlq`) holds at least one message.

## What it means

A consumer tried an event five times and gave up. The event was set aside, not dropped:

| Queue | Consumer | Effect until it is handled |
|---|---|---|
| `campaign.donation-events.dlq` | campaign service | A campaign's total is missing a donation (or still includes a refunded one). The nightly reconciliation reports it as `TOTAL_MISMATCH` |
| `auth.donation-mail.dlq` | auth service | Someone did not get a receipt, a refund confirmation or a beneficiary's notice |
| `auth.payout-mail.dlq` | auth service | A beneficiary was not told that a payout reached their bank account |

## Check

1. RabbitMQ management page → Queues → the `.dlq` queue → "Get messages" (choose "Nack
   message requeue true" so they stay). The `x-death` header says when the message was set
   aside and from which queue; the event's body says which donation or payout it is about.
2. Why it failed is in the consumer's error log from that time:
   `{service="campaign-service", level="ERROR"}` (or `auth-service`). The line's trace shows
   the failing step.

## Fix

1. Fix the cause first (a bug, a campaign that was deleted, a database that refused).
2. Move the messages back to the main queue (`campaign.donation-events`,
   `auth.donation-mail` or `auth.payout-mail`). In the management page this is "Move messages", which needs the
   shovel plugins (`rabbitmq-plugins enable rabbitmq_shovel rabbitmq_shovel_management`).
   It is safe to replay: both consumers apply each event once (the campaign service by
   donation ID, the auth service by event ID).
3. If an event can never be applied (for example, its campaign no longer exists), record why
   and delete it; the reconciliation will keep reporting the difference until the ledger is
   corrected.

## Done when

The dead-letter queues are empty and the next reconciliation run finds no `TOTAL_MISMATCH`.
