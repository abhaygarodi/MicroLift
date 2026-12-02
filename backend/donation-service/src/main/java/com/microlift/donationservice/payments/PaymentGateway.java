package com.microlift.donationservice.payments;

import java.util.List;

/**
 * The payment provider, as the rest of the service sees it. Card and UPI details never
 * reach MicroLift: the browser pays on the provider's own checkout, and this interface only
 * creates orders, checks what the provider says happened and verifies that it was really
 * the provider speaking.
 */
public interface PaymentGateway {

    /** A short upper-case name stored with each donation, for example {@code RAZORPAY}. */
    String name();

    /** The public key the browser needs to open the checkout. Never the secret. */
    String publicKeyId();

    /** Creates an order for an amount the server has already validated. */
    GatewayOrder createOrder(long amountMinor, String currency, String receipt);

    /** Whether the signature the browser returned after checkout matches this order and payment. */
    boolean isValidCheckoutSignature(String orderId, String paymentId, String signature);

    /** Asks the provider for the current state of a payment. */
    GatewayPayment fetchPayment(String paymentId);

    /** Every payment attempt the provider has for an order; empty if nobody tried to pay it. */
    List<GatewayPayment> paymentsOfOrder(String orderId);

    /** Takes the money of an authorised payment. Returns the payment as it is afterwards. */
    GatewayPayment capture(String paymentId, long amountMinor, String currency);

    /** Whether a webhook body was signed by the provider. */
    boolean isValidWebhookSignature(byte[] rawBody, String signature);

    /** An order at the provider. */
    record GatewayOrder(String id, long amountMinor, String currency) {
    }

    /** A payment at the provider. Amounts are in paise. */
    record GatewayPayment(String id, String orderId, long amountMinor, String currency, PaymentState state,
            String method, long feeMinor, long taxMinor) {
    }

    /** Where a payment stands. Only CAPTURED means the money is held for the campaign. */
    enum PaymentState {
        CREATED, AUTHORIZED, CAPTURED, FAILED, REFUNDED
    }
}
