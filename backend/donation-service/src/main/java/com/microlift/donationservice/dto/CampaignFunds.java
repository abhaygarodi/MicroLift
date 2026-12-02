package com.microlift.donationservice.dto;

/**
 * Where a campaign's money stands, in paise. Worked out from the donation ledger and the
 * payouts every time it is asked for; nothing here is stored.
 *
 * @param receivedMinor  donations captured and not refunded
 * @param feesMinor      what the payment provider kept from those donations
 * @param paidOutMinor   payouts whose bank transfer is recorded
 * @param reservedMinor  payouts requested or approved but not yet paid
 * @param availableMinor what a new payout may still take: received - fees - paid out - reserved
 */
public record CampaignFunds(
        long campaignId,
        String currency,
        long receivedMinor,
        long feesMinor,
        long paidOutMinor,
        long reservedMinor,
        long availableMinor) {
}
