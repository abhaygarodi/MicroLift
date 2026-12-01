package com.microlift.donationservice.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Sent by the web app after the payment step to record the donation. */
public record VerifyDonationRequest(
        @NotNull(message = "Amount is required")
        @Positive(message = "Amount must be greater than zero")
        Double amount,

        @NotNull(message = "Campaign is required")
        @Positive(message = "Campaign is not valid")
        Long campaignId,

        @NotNull(message = "Donor is required")
        @Positive(message = "Donor is not valid")
        Long donorId,

        @JsonProperty("isAnonymous")
        @JsonAlias("anonymous")
        boolean anonymous,

        @Size(max = 255, message = "Payment reference is too long")
        String paymentId) {
}
