package com.microlift.donationservice.dto;

import com.microlift.common.money.Paise;
import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.entity.Donation;
import java.time.Instant;

/**
 * What the API tells callers about a donation.
 *
 * <p>{@code amountMinor} is the exact amount in paise. {@code amount} is the same in rupees
 * and {@code donatedAt} and {@code transactionId} repeat other fields, because the current
 * web app reads those names.
 */
public record DonationResponse(
        Long id,
        Double amount,
        long amountMinor,
        String currency,
        Long donorId,
        Long campaignId,
        boolean anonymous,
        String transactionId,
        String paymentMethod,
        String status,
        Instant donatedAt,
        Instant createdAt) {

    /** Everything: for the donor themself and for administrators. */
    public static DonationResponse from(Donation donation) {
        return of(donation, donation.getDonorId(), donation.getGatewayPaymentId());
    }

    /**
     * What a given caller may see. An anonymous donation keeps its donor hidden from everyone
     * except the donor and administrators, and payment references are never shown to others.
     */
    public static DonationResponse visibleTo(CurrentUser caller, Donation donation) {
        if (caller.isAdmin() || caller.is(donation.getDonorId())) {
            return from(donation);
        }
        return of(donation, donation.isAnonymous() ? null : donation.getDonorId(), null);
    }

    private static DonationResponse of(Donation donation, Long donorId, String transactionId) {
        return new DonationResponse(
                donation.getId(),
                Paise.toRupees(donation.getAmountMinor()),
                donation.getAmountMinor(),
                donation.getCurrency(),
                donorId,
                donation.getCampaignId(),
                donation.isAnonymous(),
                transactionId,
                donation.getPaymentMethod(),
                donation.getStatus().name(),
                donation.getCapturedAt() != null ? donation.getCapturedAt() : donation.getCreatedAt(),
                donation.getCreatedAt());
    }
}
