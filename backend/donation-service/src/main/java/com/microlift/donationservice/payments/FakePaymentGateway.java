package com.microlift.donationservice.payments;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A stand-in for the payment provider, for a developer's machine and for tests. No money
 * moves. It keeps orders and payments in memory and signs exactly as the real provider
 * does, so everything around it (signature checks, webhooks, the ledger) runs for real.
 *
 * <p>It is never used unless {@code microlift.payments.gateway=fake} is set, and the
 * configuration refuses to create it under a production profile.
 */
public class FakePaymentGateway implements PaymentGateway {

    private final String signingSecret;
    private final Map<String, GatewayOrder> orders = new ConcurrentHashMap<>();
    private final Map<String, GatewayPayment> payments = new ConcurrentHashMap<>();
    private final Map<String, Instant> created = new ConcurrentHashMap<>();
    private final AtomicInteger lookups = new AtomicInteger();
    private final AtomicInteger listFailures = new AtomicInteger();
    private volatile int listFailuresFrom;
    private volatile boolean lookupsFail;

    public FakePaymentGateway(String signingSecret) {
        this.signingSecret = signingSecret;
    }

    @Override
    public String name() {
        return "FAKE";
    }

    @Override
    public String publicKeyId() {
        return "fake_key";
    }

    @Override
    public GatewayOrder createOrder(long amountMinor, String currency, String receipt) {
        GatewayOrder order = new GatewayOrder("order_fake_" + UUID.randomUUID().toString().replace("-", ""),
                amountMinor, currency);
        orders.put(order.id(), order);
        return order;
    }

    /**
     * Plays the part of the donor paying on the provider's checkout page: marks the order
     * paid and returns what the checkout would hand back to the browser.
     */
    public CheckoutResult pay(String orderId) {
        GatewayOrder order = orders.get(orderId);
        if (order == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        }
        String paymentId = "pay_fake_" + UUID.randomUUID().toString().replace("-", "");
        payments.put(paymentId, new GatewayPayment(paymentId, orderId, order.amountMinor(), order.currency(),
                PaymentState.CAPTURED, "fake", 0, 0, 0));
        created.put(paymentId, Instant.now());
        return new CheckoutResult(orderId, paymentId, HmacSignatures.sign(orderId + "|" + paymentId, signingSecret));
    }

    @Override
    public boolean isValidCheckoutSignature(String orderId, String paymentId, String signature) {
        return HmacSignatures.matches((orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8), signingSecret, signature);
    }

    @Override
    public GatewayPayment fetchPayment(String paymentId) {
        GatewayPayment payment = payments.get(paymentId);
        if (payment == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The payment provider does not know this payment");
        }
        return payment;
    }

    @Override
    public Optional<GatewayPayment> findPayment(String paymentId) {
        lookups.incrementAndGet();
        if (lookupsFail) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The payment provider is not available");
        }
        return Optional.ofNullable(payments.get(paymentId));
    }

    /** Whether this stand-in has the payment, without counting as a lookup. For tests. */
    public boolean knows(String paymentId) {
        return payments.containsKey(paymentId);
    }

    /** Makes every {@link #findPayment} fail until called with false. For tests of a provider that does not answer. */
    public void failLookups(boolean fail) {
        lookupsFail = fail;
    }

    /** How many payments have been looked up one at a time ({@link #findPayment}), for tests. */
    public int lookups() {
        return lookups.get();
    }

    /**
     * Makes the next {@code times} requests for a page of the payment list fail, for pages from
     * {@code fromSkip} on. For tests of a provider that does not answer; 0 times ends it.
     */
    public void failListPages(int fromSkip, int times) {
        listFailuresFrom = fromSkip;
        listFailures.set(times);
    }

    @Override
    public List<GatewayPayment> paymentsCreated(Instant from, Instant to, int skip, int count) {
        if (skip >= listFailuresFrom && listFailures.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The payment provider is not available");
        }
        // To the second, as the real provider does.
        long first = from.getEpochSecond();
        long last = to.getEpochSecond();
        return created.entrySet().stream()
                .filter(entry -> entry.getValue().getEpochSecond() >= first && entry.getValue().getEpochSecond() <= last)
                .sorted(Map.Entry.<String, Instant>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .skip(skip)
                .limit(count)
                .map(entry -> payments.get(entry.getKey()))
                .toList();
    }

    @Override
    public List<GatewayPayment> paymentsOfOrder(String orderId) {
        return payments.values().stream().filter(payment -> payment.orderId().equals(orderId)).toList();
    }

    @Override
    public GatewayPayment capture(String paymentId, long amountMinor, String currency) {
        return fetchPayment(paymentId);
    }

    @Override
    public boolean isValidWebhookSignature(byte[] rawBody, String signature) {
        return HmacSignatures.matches(rawBody, signingSecret, signature);
    }

    /** What the provider's checkout returns to the browser once the donor has paid. */
    public record CheckoutResult(String orderId, String paymentId, String signature) {
    }
}
