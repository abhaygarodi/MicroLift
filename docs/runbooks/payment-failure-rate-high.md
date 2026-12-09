# PaymentFailureRateHigh

- **Severity:** warning
- **Fires when:** over the last 30 minutes more than 25% of finished payments failed, with at
  least 5 payments in that time (`failed / (captured + failed)` of
  `microlift_donations_total`).

## What it means

Donors try to pay and the provider declines. Some failures are normal (wrong card details,
insufficient funds); a jump is not. The two usual causes pull in opposite directions:

- **Card testing:** someone is trying stolen cards with small donations. This can get the
  Razorpay account suspended. Signs: many small amounts, from few addresses, often new
  accounts.
- **A provider or bank problem:** a payment method is failing for everyone. Signs: normal
  amounts and donors, failures concentrated on one method.

## Check

1. Donations dashboard: "Donations" by event. Did "started" also jump (testing), or only
   "failed" (provider)?
2. Razorpay dashboard, Payments, filtered to "failed": the error reasons and methods.
3. Services dashboard, "Client errors (4xx) per second": a rise in `429` means the rate
   limiter is already refusing someone. In production the load balancer's access log and the
   WAF show the addresses.
4. Razorpay's status page.

## Fix

- **Card testing:** tighten the limits on starting donations (`RATE_LIMIT_*` on the gateway),
  raise the minimum donation, and in production turn on the WAF challenge for the donate
  path. Tell Razorpay if they have not already contacted you.
- **Provider problem:** nothing to repair here. Watch it, and tell donors on the site if it
  lasts.

## Done when

The share of failed payments is back to its usual level for an hour.
