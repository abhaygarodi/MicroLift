package com.microlift.donationservice.dto;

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

    public static DonationResponse from(Donation donation) {
        return new DonationResponse(
                donation.getId(),
                donation.getAmount(),
                donation.getDonorId(),
                donation.getCampaignId(),
                donation.isAnonymous(),
                donation.getTransactionId(),
                donation.getPaymentMethod(),
                donation.getStatus() == null ? null : donation.getStatus().name(),
                donation.getDonatedAt());
    }
}
