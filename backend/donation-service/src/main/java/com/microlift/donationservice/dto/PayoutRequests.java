package com.microlift.donationservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Request bodies of the payout endpoints. */
public final class PayoutRequests {

    private PayoutRequests() {
    }

    /** Ask for some of a campaign's money to be paid to its beneficiary. The amount is in paise. */
    public record Create(
            @NotNull(message = "Campaign is required")
            @Positive(message = "Campaign is not valid")
            Long campaignId,

            @NotNull(message = "Amount is required")
            @Positive(message = "Amount must be greater than zero")
            Long amountMinor) {
    }

    /** Record that the bank transfer of an approved payout was made. */
    public record MarkPaid(
            @NotBlank(message = "The bank reference of the transfer is required")
            @Size(max = 64, message = "The bank reference is too long")
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9 ._/-]*", message = "The bank reference has characters that are not allowed")
            String bankReference) {
    }

    /** Refuse or withdraw a payout that has not been paid. */
    public record Reject(
            @NotBlank(message = "A reason is required")
            @Size(max = 255, message = "The reason is too long")
            String reason) {
    }
}
