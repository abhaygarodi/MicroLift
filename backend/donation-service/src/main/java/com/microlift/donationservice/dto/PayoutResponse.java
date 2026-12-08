package com.microlift.donationservice.dto;

import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.entity.Payout;
import java.time.Instant;

/**
 * What the API tells callers about a payout; {@code amountMinor} is in paise. Which
 * administrator did what is shown to administrators only.
 */
public record PayoutResponse(
        Long id,
        Long campaignId,
        Long beneficiaryId,
        long amountMinor,
        String currency,
        String status,
        String transactionReference,
        Long requestedBy,
        Long approvedBy,
        Instant approvedAt,
        String rejectionReason,
        Instant createdAt,
        Instant processedAt) {

    public static PayoutResponse visibleTo(CurrentUser caller, Payout payout) {
        boolean staff = caller.isAdmin();
        return new PayoutResponse(
                payout.getId(),
                payout.getCampaignId(),
                payout.getBeneficiaryId(),
                payout.getAmountMinor(),
                payout.getCurrency(),
                payout.getStatus().name(),
                payout.getTransactionReference(),
                staff ? payout.getRequestedBy() : null,
                staff ? payout.getApprovedBy() : null,
                payout.getApprovedAt(),
                payout.getRejectionReason(),
                payout.getCreatedAt(),
                payout.getProcessedAt());
    }
}
