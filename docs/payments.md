# Payments and the money path

How a donation becomes money held for a campaign, and what keeps the numbers right when
things go wrong. The design decisions are recorded in [ADR 0004](adr/0004-money-and-funds-consistency.md)
and [ADR 0005](adr/0005-payments-razorpay.md).

## Rules that never bend

1. **Money is whole paise.** Amounts are `BIGINT` columns named `*_minor` and `long` in
   Java. Rupees with decimals exist only in API fields kept for the current web app.
2. **The provider decides whether money arrived.** A donation is `CAPTURED` only when the
   payment provider itself reports the payment as captured, for exactly that order, amount
   and currency. What the browser says is never enough.
3. **The donation ledger is the record.** The `donations` table says what was received. A
   campaign's raised total is derived from it and can lag by a second or two.
4. **Everything can happen twice.** Confirmations, provider notifications and broker
   messages are all repeated in real life. Each is applied once.

## The flow

```
Browser                Gateway   donation-service          Razorpay        RabbitMQ      campaign-service
   | POST /api/donations/orders ---->|                         |               |                |
   |                                 |-- is the campaign open? ---------------------------------->|
   |                                 |-- create order -------->|               |                |
   |<---- orderId, amount, keyId ----|  (donation PENDING)     |               |                |
   |                                                                                            |
   |== donor pays on Razorpay's own checkout (card and UPI details never reach MicroLift) ======|
   |                                                                                            |
   | POST /api/donations/confirm --->|-- check signature       |               |                |
   |                                 |-- fetch payment ------->|               |                |
   |<---- donation CAPTURED ---------|  CAPTURED + outbox row, one transaction |                |
   |                                 |<-- webhook: payment.captured (signed) --|                |
   |                                 |  already captured: nothing changes      |                |
   |                                 |-- outbox publisher ---- donation.captured ->|----------->|
   |                                 |                                         |   total += amount, once
```

- **Order.** `POST /api/donations/orders` takes the campaign and the amount in paise
  (`amountMinor`). The server checks the limits (₹10 to ₹5,00,000 by default), asks the
  campaign service whether the campaign is open, and creates the order. An
  `Idempotency-Key` header makes a retried request return the same order. A beneficiary
  cannot donate to their own campaign.
- **Confirm.** `POST /api/donations/confirm` receives what the checkout returned
  (`orderId`, `paymentId`, `signature`). The signature proves the values came from the
  provider; the service then fetches the payment from the provider and compares order,
  amount and currency before capturing. If the money was not taken the answer is `402`.
- **Webhook.** `POST /api/v1/webhooks/razorpay` is what makes a donation count even if the
  donor closes the browser after paying. It needs no login: the body must carry the
  provider's signature, checked against the webhook secret over the exact bytes received.
  Each notification is stored under the provider's event ID before it is applied, in the
  same transaction, so repeats are recognised.
- **Announce.** When a donation is captured, an event row is written to `outbox_events` in
  the same transaction. A publisher sends waiting rows to RabbitMQ and marks them sent only
  when the broker confirms it stored the message in a queue. If the broker is down the rows
  wait; nothing is lost.
- **Total.** The campaign service records each event under its ID in
  `campaign_contributions` and, only if that row is new, adds the amount with a single
  `UPDATE ... SET raised = raised + ?`. Reaching the goal completes the campaign. A message
  that cannot be applied goes to a dead-letter queue instead of being dropped or blocking
  the queue.

## Donation states

| State | Meaning | Becomes |
|---|---|---|
| `PENDING` | An order exists; no money yet | `CAPTURED`, `FAILED` |
| `CAPTURED` | The provider holds the money for the campaign | `REFUNDED` |
| `FAILED` | The payment did not go through | `CAPTURED` (a later attempt on the same order succeeded) |
| `REFUNDED` | The whole amount went back to the donor | nothing |

A late "failed" notification never undoes a captured donation. A partial refund is not
applied automatically: it is logged as an error for a person to handle.

## Running with Razorpay

Set these for the donation service (in `.env` locally, in AWS Secrets Manager when deployed):

| Variable | Value |
|---|---|
| `PAYMENT_GATEWAY` | `razorpay` |
| `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | The key pair from the Razorpay dashboard. `rzp_test_...` takes no real money; `rzp_live_...` does. |
| `RAZORPAY_WEBHOOK_SECRET` | The secret you type when adding the webhook in the dashboard |

In the Razorpay dashboard add a webhook to `https://<your domain>/api/v1/webhooks/razorpay`
for the events `payment.captured`, `payment.failed` and `refund.processed`.

The service refuses to start if `PAYMENT_GATEWAY` is `razorpay` and a key is missing, so it
can never silently accept "payments" that are not real.

## Running without real payments

`PAYMENT_GATEWAY=fake` replaces the provider with a stand-in that keeps orders in memory
and signs exactly as Razorpay does. The whole flow, signature checks included, runs for
real, but no money moves. It is for a developer's machine and for tests:

- `POST /api/donations/fake-checkout` plays the donor paying an order.
- The mock steps of the current web app (`create-payment-intent`, `verify`) work only in
  this mode and answer `410 Gone` with Razorpay.
- The service logs a loud warning at start and refuses this mode under a production profile.

## What to watch in operation

| Signal | Where | Why it matters |
|---|---|---|
| Rows in `outbox_events` with `published_at IS NULL` for more than a minute | donation database | The broker is unreachable or has no queue; totals are falling behind |
| Messages in `campaign.donation-events.dlq` | RabbitMQ | An event could not be applied; a total is missing an amount |
| Log lines "does not match donation" or "Partial refund" | donation service | A payment needs a person to look |
| `PENDING` donations older than 15 minutes | donation database | Abandoned checkouts, or notifications that are not arriving |

## Not built yet

Payouts tied to a campaign and to the money actually available, a job that settles donations
stuck in `PENDING`, the nightly comparison of ledger, totals and Razorpay settlements, and
donation emails. These are the remaining parts of the money-path phase.
