# DonationsStuckPending

- **Severity:** warning
- **Fires when:** for 15 minutes there have been donations still `PENDING` more than 90
  minutes after they started (`microlift_donations_pending_stale > 0`).

## What it means

Every 5 minutes, a job asks the provider about each order pending for more than 15 minutes.
It captures the ones that were paid and closes as unpaid those older than an hour. A
donation pending for 90 minutes means the job could not settle it. If the donor did pay,
their money has been taken and is not yet counted.

## Check

1. Donation service log: `{service="donation-service"} |= "Could not settle pending donation"`.
   The line says why the provider could not answer for the order.
2. Is the provider reachable, and are the Razorpay keys valid? An expired or rotated
   `RAZORPAY_KEY_SECRET` makes every lookup fail.
3. Which donations: `SELECT id, created_at, gateway_order_id FROM donations WHERE status =
   'PENDING' AND created_at < UTC_TIMESTAMP() - INTERVAL 90 MINUTE;` in the donation database.

## Fix

- **Provider unreachable or keys wrong:** fix the keys or wait for the provider; the job
  settles everything at its next run.
- **On a developer machine:** donations started with `PAYMENT_GATEWAY=fake` cannot be
  looked up after switching to `razorpay`, or after the service restarts (the stand-in keeps
  its orders in memory). They are test data. Running the stack in fake mode closes them as
  unpaid within an hour; or leave them, they do no harm.

## Done when

`microlift_donations_pending_stale` is back to 0 (Donations dashboard, "Stuck pending
donations").
