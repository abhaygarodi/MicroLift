package com.microlift.donationservice.dto;

/**
 * What the browser needs to open the payment provider's checkout for a donation.
 *
 * @param donationId  the donation this order belongs to
 * @param orderId     the provider's order, to pass to its checkout
 * @param amountMinor the amount in paise, as validated by the server
 * @param gateway     which provider to load, for example {@code RAZORPAY}
 * @param keyId       the provider's public key for the checkout
 */
public record CheckoutResponse(
        Long donationId,
        String orderId,
        long amountMinor,
        String currency,
        String gateway,
        String keyId) {
}
