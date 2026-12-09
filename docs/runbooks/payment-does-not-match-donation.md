# PaymentDoesNotMatchDonation

- **Severity:** critical
- **Fires when:** in the last hour the provider reported a payment for one of our orders
  whose amount or currency differs from the donation (`microlift_payment_mismatches_total`
  went up).

## What it means

The donation service did **not** capture it; it refuses money that does not match what the
donor was asked to give, and logs the case for a person. Until someone acts, the donor has
paid and the donation is not counted.

It should never happen. It points to a bug in how orders are created, or to someone
tampering with the checkout.

## Check

1. Donation service log: `{service="donation-service"} |= "does not match donation"`. The
   line gives the donation ID and the provider's payment ID; no card or personal details are
   logged.
2. In the Razorpay dashboard, open that payment: amount, currency and order. The order's
   receipt is `donation-<id>`, our donation ID.
3. Compare with the donation in the donation database:
   `SELECT id, status, amount_minor, currency, gateway_order_id FROM donations WHERE id = <id>;`

## Fix

- **Tampering** (the order was paid with a different amount): refund the payment in the
  Razorpay dashboard. The donation stays unpaid. Keep the evidence.
- **Our bug** (the order was created with the wrong amount): refund it, fix the cause with a
  test, and ask the donor to donate again.

The refund comes back as a notification and is recorded; nothing is changed by hand in the
database.

## Done when

Every mismatching payment is refunded or explained, and the cause is fixed. The alert clears
an hour after the last mismatch.
