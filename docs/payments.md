# Payments and the money path

How a donation becomes money held for a campaign, and what keeps the numbers right when
things go wrong. The design decisions are recorded in [ADR 0004](adr/0004-money-and-funds-consistency.md)
and [ADR 0005](adr/0005-payments-razorpay.md).

## Rules that never bend

1. **Money is whole paise.** Amounts are `BIGINT` columns named `*_minor` and `long` in
   Java, and every amount in the API is in paise. Rupees exist only on screen and in emails.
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
- **Catch-up.** Both the confirmation and the webhook can be lost. Every five minutes a job
  takes the donations that have been `PENDING` for more than 15 minutes and asks the
  provider what happened to each order. Money that was taken is captured exactly as above.
  An order nobody paid is closed as `FAILED` after an hour; if a payment still arrives for
  it later, the donation is captured all the same.
- **Announce.** When a donation is captured, an event row is written to `outbox_events` in
  the same transaction. A publisher sends waiting rows to RabbitMQ and marks them sent only
  when the broker confirms it stored the message in a queue. If the broker is down the rows
  wait; nothing is lost. An event the broker has no queue for waits on its own, without
  holding back the others.
- **Emails.** The auth service, which is the one that knows names and addresses, receives
  the same event on its own queue and sends a receipt to the donor and a notice to the
  beneficiary (naming the donor unless the donation is anonymous). Each event is recorded
  under its ID first, so a repeated delivery sends nothing. The receipt states what was
  received; it is not a tax receipt.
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

## Payouts

Money leaves a campaign only as a payout to its beneficiary, and only like this:

| Step | Who | What happens |
|---|---|---|
| Request | An administrator | `POST /api/payouts` with the campaign and the amount in paise. The amount is set aside at once. Refused with `409` if the campaign does not have it. |
| Approve | A **different** administrator | `PUT /api/payouts/{id}/approve`. The money is checked again, because a donation may have been refunded since the request. |
| Pay | Any administrator | The bank transfer is made outside MicroLift. `PUT /api/payouts/{id}/paid` records its bank reference (UTR); a reference can be used once. |
| Reject | Any administrator | `PUT /api/payouts/{id}/reject` with a reason, at any time before the payout is paid. The amount becomes available again. |

States: `PENDING` (requested) → `APPROVED` → `PROCESSED` (paid), or `REJECTED`.

**What a campaign has available** is worked out from the ledger each time, never stored:

```
available = donations captured and not refunded
          - what the payment provider kept from them (its fee, tax included)
          - payouts already paid
          - payouts requested or approved but not yet paid
```

`GET /api/payouts/campaign/{id}/funds` shows these numbers to the campaign's beneficiary and
to administrators.

Things that are guaranteed, each by a test:

- Two payouts of the same campaign are decided one after the other (each locks the
  campaign's row in `campaign_fund_locks`), so thirty requests arriving together can never
  set aside more than the campaign has.
- The administrator who requested a payout cannot approve it. The database refuses such a
  row as well (`ck_payouts_two_people`), so a bug in the code could not get around it.
- A payout cannot be marked as paid without an approver on record and a bank reference.
- Only a campaign an administrator has approved (active or completed) can be paid out, and
  the payout always goes to that campaign's beneficiary.

A refund that arrives **after** a payout was approved or paid cannot be prevented, because
the refund has already happened at the provider. The campaign then shows a negative
available amount, and no further payout is possible until donations cover it. Recovering
the difference is a matter for a person.

The second administrator is created with `POST /api/admin/administrators` (name and email).
The account gets a link by email to choose a password; the inviting administrator never
knows it.

## The nightly reconciliation

Every night at 02:30 India time the donation service checks that the books add up. It
changes no money and repairs nothing; it compares, and writes down what it finds.

| Comparison | A finding means |
|---|---|
| Each campaign's raised total against the ledger (donations captured and not refunded) | `TOTAL_MISMATCH`: an event was lost, is stuck in a dead-letter queue, or was applied wrongly. `CAMPAIGN_UNKNOWN`: the ledger holds money for a campaign that no longer exists |
| Events waiting in the outbox for more than 15 minutes | `EVENTS_NOT_SENT`: the broker is not taking events; totals and emails are behind |
| Payouts paid or waiting against what each campaign received after fees | `PAYOUTS_EXCEED_FUNDS`: a donation was refunded after a payout was requested or paid |
| Every donation captured in the last 48 hours against the payment at the provider | `PROVIDER_MISMATCH`: the provider has no such payment, reports it as refunded or not captured, took a different amount, or has refunded part of it |

Two rules keep the result honest:

- **Money in motion is not a discrepancy.** A total that differs is read again after 30
  seconds, together with the ledger. It is reported only if the ledger stood still in
  between and the total still differs.
- **"Could not check" is never "all is well".** If the campaign service or the provider
  does not answer, the run records a `CHECK_FAILED` finding and ends as `INCOMPLETE`, not
  as `OK`.

A run ends as `OK`, `DISCREPANCIES` or `INCOMPLETE`. Anything but `OK` is logged as an
error (`Reconciliation run N ended as ...`), which is the line the production alert is
built on. Administrators read the results at `GET /api/reconciliation/runs` and
`GET /api/reconciliation/runs/{id}`, and can start a run at any time with
`POST /api/reconciliation/runs` (it answers at once; read the run again for the result).

With several instances of the service, each night is claimed in the database
(`reconciliation_runs.scheduled_for` is unique), so exactly one of them runs it.

Settings: `RECONCILIATION_CRON` (default `0 30 2 * * *`; `-` turns the nightly run off),
`RECONCILIATION_ZONE` (default `Asia/Kolkata`) and `RECONCILIATION_CONFIRM_AFTER` (default
`30s`).

What it does not do yet: compare with Razorpay's settlement reports, that is, check that
the captured money actually reached the bank account. That needs a real Razorpay account
to build against.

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

### Trying it on your machine with test keys

1. In the Razorpay dashboard switch on **Test Mode** and generate a key under **Account &
   Settings → API Keys**. When asked for server IPs choose **Generate without IP
   whitelist**: test keys then work from any address.
2. Put the key pair in `.env`, make up a long random `RAZORPAY_WEBHOOK_SECRET`, set
   `PAYMENT_GATEWAY=razorpay` and run `docker compose up -d --build`.
3. Donate in the web app. Razorpay's checkout opens; choose **Netbanking**, any bank, and
   press **Success** on Razorpay's demo bank page. No money moves.

Razorpay cannot reach `localhost`, so locally no webhook arrives; the donation is confirmed
by the browser's confirm call, which asks Razorpay directly. Add the webhook once the site
has a public address.

The live checks in `tests/smoke` use the stand-in provider; run them with
`PAYMENT_GATEWAY=fake`.

Verified on 2026-12-06 with test keys: a ₹500 netbanking donation was captured at Razorpay
(fee ₹11.80 including ₹1.80 GST), recorded as `CAPTURED`, added to the campaign total, and
the receipt and the beneficiary's notice were emailed.

## Running without real payments

`PAYMENT_GATEWAY=fake` replaces the provider with a stand-in that keeps orders in memory
and signs exactly as Razorpay does. The whole flow, signature checks included, runs for
real, but no money moves. It is for a developer's machine and for tests:

- `POST /api/donations/fake-checkout` plays the donor paying an order. It answers
  `410 Gone` when Razorpay is in use.
- The service logs a loud warning at start and refuses this mode under a production profile.

## What to watch in operation

Most of these signals are now alerts. Each alert sends an email and links to its runbook;
the "Donations" dashboard in Grafana shows the same numbers over time. See
[observability.md](observability.md) for the full list.

| Signal | Alert (runbook) | Why it matters |
|---|---|---|
| Rows in `outbox_events` with `published_at IS NULL` for more than a minute | [EventsNotDelivered](runbooks/events-not-delivered.md) | The broker is unreachable or has no queue; totals are falling behind |
| Messages in `campaign.donation-events.dlq` or `auth.donation-mail.dlq` | [DeadLetters](runbooks/dead-letters.md) | An event could not be applied (a total is missing an amount) or could not be turned into emails (someone did not get their receipt) |
| A captured payment that does not match its donation | [PaymentDoesNotMatchDonation](runbooks/payment-does-not-match-donation.md) | A payment needs a person to look |
| Refused or failing webhooks | [PaymentWebhooksFailing](runbooks/payment-webhooks-failing.md) | Wrong secret or forged calls; captures then arrive only through the catch-up job |
| More than a quarter of payments failing (at least 5 in 30 minutes) | [PaymentFailureRateHigh](runbooks/payment-failure-rate-high.md) | Stolen cards being tried on the donation form, or a problem at the provider |
| `PENDING` donations older than an hour | [DonationsStuckPending](runbooks/donations-stuck-pending.md) | The catch-up job is not running, or the provider is not answering it |
| The nightly run ended as `DISCREPANCIES` or `INCOMPLETE`, or did not run | [ReconciliationFoundDiscrepancies, ReconciliationIncomplete, ReconciliationOverdue](runbooks/reconciliation.md) | The books do not add up, could not be checked, or were not checked; read the run at `/api/reconciliation/runs/N` |
| Log line "Partial refund" | none (log only) | A refund needs a person to record what happened |
| Log line "Pending donations settled: N captured" with N often above zero | none (log only) | Webhooks are not arriving; check the webhook address and secret |

## Running without real payments

`PAYMENT_GATEWAY=fake` replaces the provider with a stand-in that keeps orders in memory
and signs exactly as Razorpay does. The whole flow, signature checks included, runs for
real, but no money moves. It is for a developer's machine and for tests:

- `POST /api/donations/fake-checkout` plays the donor paying an order. It answers
  `410 Gone` when Razorpay is in use.
- The service logs a loud warning at start and refuses this mode under a production profile.

## What to watch in operation

| Signal | Where | Why it matters |
|---|---|---|
| Rows in `outbox_events` with `published_at IS NULL` for more than a minute | donation database | The broker is unreachable or has no queue; totals are falling behind |
| Messages in `campaign.donation-events.dlq` | RabbitMQ | An event could not be applied; a total is missing an amount |
| Messages in `auth.donation-mail.dlq` | RabbitMQ | An event could not be turned into emails; someone did not get their receipt |
| Log lines "does not match donation" or "Partial refund" | donation service | A payment needs a person to look |
| Log line "Reconciliation run N ended as DISCREPANCIES" or "INCOMPLETE" | donation service | The nightly check found books that do not add up, or could not check; read the run at `/api/reconciliation/runs/N` |
| No reconciliation run with today's date | `GET /api/reconciliation/runs` | The nightly check did not run |
| `PENDING` donations older than an hour | donation database | The catch-up job is not running, or the provider is not answering it |
| Log line "Pending donations settled: N captured" with N often above zero | donation service | Webhooks are not arriving; check the webhook address and secret |

## Not built yet

Comparing the ledger with Razorpay's settlement reports (see the nightly reconciliation
above), and emails about refunds and payouts. These are the remaining parts of the
money-path phase. Bank transfers for payouts are made by hand and recorded; sending them
through the provider's payout API is a later decision.
