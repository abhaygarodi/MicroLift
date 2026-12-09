# EventsNotDelivered

- **Severity:** critical
- **Fires when:** for 3 minutes the oldest event waiting in the donation service's outbox has
  waited more than 2 minutes (`microlift_outbox_oldest_age_seconds > 120`). Normally events
  leave within a second.

## What it means

Paid donations are saved, but the broker is not taking their events, so campaign totals and
receipt emails fall behind. Nothing is lost; everything waiting is sent once the cause is
gone. If RabbitMQ is down this alert is held back in favour of
[MessageBrokerDown](message-broker-down.md).

## Check

1. Donations dashboard: "Events waiting for the broker" and "Oldest waiting event".
2. Donation service log: `{service="donation-service"} |= "Outbox events could not be published"`.
   The line gives the broker's error. If instead the log says "The broker has no queue for
   [payout.paid] events yet" (or another kind), the broker is fine but the consumer of that
   kind has not declared its queue: only those events wait, the others are sent.
3. RabbitMQ management page: does the exchange `microlift.events` exist, and are the queues
   bound to it? `payout.paid` needs `auth.payout-mail`; `donation.*` needs
   `campaign.donation-events` and `auth.donation-mail`.

## Fix

- **Broker reachable but refusing:** usually credentials or a missing exchange after the
  broker was rebuilt. Restarting the campaign and auth services declares their queues
  again; restarting the donation service re-declares the exchange.
- **No queue for one kind of event:** start (or restart) the service that consumes it, in
  the version that declares the queue. This happens when the donation service is updated
  with a new kind of event before its consumer.
- **Donation service not running its publisher:** restart it; the outbox is read again at
  start.

## Done when

"Events waiting for the broker" is back at 0 and campaign totals have caught up.
