package com.microlift.donationservice.dto;

import com.microlift.donationservice.entity.Payout;
import java.time.LocalDateTime;

/** What the API tells callers about a payout. Field names match what the web app reads. */
public record PayoutResponse(
        Long id,
        Long beneficiaryId,
        Double amount,
        String status,
        String transactionReference,
        LocalDateTime createdAt,
        LocalDateTime processedAt) {

    public static PayoutResponse from(Payout payout) {
        return new PayoutResponse(
                payout.getId(),
                payout.getBeneficiaryId(),
                payout.getAmount(),
                payout.getStatus() == null ? null : payout.getStatus().name(),
                payout.getTransactionReference(),
                payout.getCreatedAt(),
                payout.getProcessedAt());
    }
}
