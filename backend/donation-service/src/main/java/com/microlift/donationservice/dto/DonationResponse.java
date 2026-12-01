package com.microlift.donationservice.dto;

import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.entity.Donation;
import java.time.LocalDateTime;

/** What the API tells callers about a donation. Field names match what the web app reads. */
public record DonationResponse(
        Long id,
        Double amount,
        Long donorId,
        Long campaignId,
        boolean anonymous,
        String transactionId,
        String paymentMethod,
        String status,
        LocalDateTime donatedAt) {

    /** Everything: for the donor themself and for administrators. */
    public static DonationResponse from(Donation donation) {
        return of(donation, donation.getDonorId(), donation.getTransactionId());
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
                donation.getAmount(),
                donorId,
                donation.getCampaignId(),
                donation.isAnonymous(),
                transactionId,
                donation.getPaymentMethod(),
                donation.getStatus() == null ? null : donation.getStatus().name(),
                donation.getDonatedAt());
    }
}
