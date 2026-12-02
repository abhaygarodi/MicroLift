package com.microlift.donationservice.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Request bodies of the donation endpoints. */
public final class DonationRequests {

    private DonationRequests() {
    }

    /**
     * Start a donation. Give the amount in paise ({@code amountMinor}); {@code amount} in
     * rupees is accepted from the current web app. Exactly one of the two.
     */
    public record Start(
            @NotNull(message = "Campaign is required")
            @Positive(message = "Campaign is not valid")
            Long campaignId,

            @Positive(message = "Amount must be greater than zero")
            Long amountMinor,

            @Positive(message = "Amount must be greater than zero")
            Double amount,

            @JsonProperty("anonymous")
            @JsonAlias("isAnonymous")
            Boolean anonymous) {

        /** A donation is public unless the donor asks otherwise, so the field may be left out. */
        public Start {
            anonymous = Boolean.TRUE.equals(anonymous);
        }

        @AssertTrue(message = "Give the amount once, as amountMinor (paise) or amount (rupees)")
        public boolean isAmountGivenOnce() {
            return (amountMinor == null) != (amount == null);
        }
    }

    /** What the provider's checkout handed back to the browser after the donor paid. */
    public record Confirm(
            @NotBlank(message = "Order is required")
            @Size(max = 64, message = "Order is not valid")
            String orderId,

            @NotBlank(message = "Payment is required")
            @Size(max = 64, message = "Payment is not valid")
            String paymentId,

            @NotBlank(message = "Signature is required")
            @Size(max = 256, message = "Signature is not valid")
            String signature) {
    }

    /** Local development only: pay an order at the stand-in provider. */
    public record FakeCheckout(
            @NotBlank(message = "Order is required")
            String orderId) {
    }

    /** The mock payment step of the current web app. Works only with the stand-in provider. */
    public record LegacyPaymentIntent(
            @NotNull(message = "Amount is required")
            @Positive(message = "Amount must be greater than zero")
            Double amount) {
    }

    /** The mock confirmation step of the current web app. Works only with the stand-in provider. */
    public record LegacyVerify(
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
            Boolean anonymous,

            @Size(max = 255, message = "Payment reference is too long")
            String paymentId) {

        public LegacyVerify {
            anonymous = Boolean.TRUE.equals(anonymous);
        }
    }
}
