# PaymentWebhooksFailing

- **Severity:** warning
- **Fires when:** in the last 15 minutes at least one payment notification from the provider
  (`POST /api/v1/webhooks/razorpay`) was refused or failed. The alert names the outcome.

## What it means

Notifications are how the donation service learns that a payment was captured, failed or
refunded. If they keep failing, donations still settle: the pending-donation job asks the
provider about every order older than 15 minutes. But they settle late, and refunds can be
missed until the nightly reconciliation finds them.

| Outcome | Meaning |
|---|---|
| `rejected` | The signature did not match. Either the webhook secret differs between Razorpay and `RAZORPAY_WEBHOOK_SECRET`, or someone is sending forged notifications |
| `invalid` | The body could not be read as a Razorpay notification |
| `error` | It was genuine and readable, but applying it failed. The provider retries it |

Notifications we do not use (`ignored`) and repeats (`duplicate`) are normal and never alert.

## Check

1. Donations dashboard, "Payment notifications" by outcome: one, or all since a time?
2. Razorpay dashboard, Settings → Webhooks: the delivery log shows each attempt and our
   answer (401 for `rejected`, 400 for `invalid`, 5xx for `error`). Refused notifications are
   counted, not logged, so this log and the dashboard are where they show.
3. For `error`: the donation service's error lines,
   `{service="donation-service", level="ERROR"}`, and their traces.

## Fix

- **rejected, all of them, since a change:** the secret. Set the same value in Razorpay and in
  `RAZORPAY_WEBHOOK_SECRET` (Secrets Manager in AWS), then restart the donation service.
  Razorpay retries failed deliveries, so nothing has to be replayed.
- **rejected, a few, with the right secret:** forged notifications. They were refused, so no
  harm was done; look at where they came from in the gateway log and block the source in
  the WAF if it continues.
- **error:** follow the error log line's trace. Usually the database or a bug; fix it, and
  the provider's retries apply the notifications.

## Done when

No new `rejected`, `invalid` or `error` outcomes for 15 minutes, and Razorpay's webhook log
shows deliveries answered with 200.
