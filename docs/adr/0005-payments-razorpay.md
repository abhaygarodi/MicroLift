# 0005 - Payments through Razorpay, webhook as source of truth

**Status:** Accepted | **Date:** 2026-11-27

## Context
Version 1 payments were a mock that always succeeded, and one endpoint recorded a successful
donation with no payment at all. Donations are in Indian rupees. The owner requires a gateway
with no charge to start.

## Decision
- Razorpay, behind a `PaymentGateway` interface. There is no setup fee; development and
  testing use Razorpay test mode, where no real money moves.
- The server creates the order from an amount it has validated. The browser uses the hosted
  Razorpay checkout, so card details never reach MicroLift.
- The signed webhook is authoritative. Events are stored under their unique provider ID and
  processed idempotently. A reconciler resolves payments stuck in a pending state.
- The fake gateway exists only for local and test profiles and refuses to start in production.

## Consequences
Going live depends on Razorpay approving the business account, which is outside the code
and can take weeks. A per-transaction fee applies to real donations and must be reflected in
the ledger.
