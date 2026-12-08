package com.microlift.donationservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Request bodies of the donation endpoints. */
public final class DonationRequests {

    private DonationRequests() {
    }

    /** Start a donation of {@code amountMinor} paise (100 paise = 1 rupee). */
    public record Start(
            @NotNull(message = "Campaign is required")
            @Positive(message = "Campaign is not valid")
            Long campaignId,

            @NotNull(message = "Amount is required")
            @Positive(message = "Amount must be greater than zero")
            Long amountMinor,

            Boolean anonymous) {

        /** A donation is public unless the donor asks otherwise, so the field may be left out. */
        public Start {
            anonymous = Boolean.TRUE.equals(anonymous);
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
}
