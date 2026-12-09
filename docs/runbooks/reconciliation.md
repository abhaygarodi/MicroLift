# Reconciliation alerts

Three alerts come from the nightly reconciliation (see
[docs/payments.md](../payments.md#the-nightly-reconciliation)), which compares campaign totals,
payouts and the provider's payments with the donation ledger. It changes no money; it reports.

| Alert | Severity | Fires when |
|---|---|---|
| ReconciliationFoundDiscrepancies | critical | The last finished run found at least one discrepancy |
| ReconciliationIncomplete | warning | The last finished run could not make at least one comparison |
| ReconciliationOverdue | warning | No run has finished for more than 26 hours |

The alerts describe the **last finished run**, so they stay until a later run comes out
clean. An administrator can start one at any time: `POST /api/v1/reconciliation/runs`.

## Check

Read the run's findings: `GET /api/v1/reconciliation/runs` (the list) and
`GET /api/v1/reconciliation/runs/<id>` as an administrator. Each finding has a kind:

| Kind | What to do |
|---|---|
| `TOTAL_MISMATCH` | A campaign's total differs from the ledger. Look for messages in `campaign.donation-events.dlq` first ([dead-letters](dead-letters.md)); replaying them usually closes it |
| `CAMPAIGN_UNKNOWN` | The ledger holds money for a campaign that no longer exists. Find out how it was deleted with money on it; this needs a person and possibly a refund |
| `EVENTS_NOT_SENT` | Events waited in the outbox for over 15 minutes. See [events-not-delivered](events-not-delivered.md) |
| `PAYOUTS_EXCEED_FUNDS` | More was paid out, or is waiting, than the campaign received after refunds. Stop pending payouts for that campaign and review it |
| `PROVIDER_MISMATCH` | The provider's record of a captured payment differs from ours (missing, refunded, another amount). Open the payment in the Razorpay dashboard and compare |
| `CHECK_FAILED` | A comparison could not be made, because the campaign service or the provider did not answer. Make sure they work, then start a new run |

For **ReconciliationOverdue**: is the donation service running at 02:30 India time, and is
`RECONCILIATION_CRON` set to something other than `-`? Each run's end is logged:
`Reconciliation run N found nothing wrong` or `Reconciliation run N ended as ...`.

## On a developer machine

With `PAYMENT_GATEWAY=fake`, the stand-in keeps its payments in memory. After the donation
service restarts, a run finds every earlier test payment missing "at the provider" and
reports each as `PROVIDER_MISMATCH`, for the 48 hours those donations stay in the comparison
window. That is test data, not a fault. It cannot happen with Razorpay, which keeps its
payments.

## Done when

A new run ends as `OK` and the alert resolves.
