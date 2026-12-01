package com.microlift.donationservice.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PaymentIntentRequest(
        @NotNull(message = "Amount is required")
        @Positive(message = "Amount must be greater than zero")
        Double amount) {
}
