package com.microlift.donationservice.service;

import com.microlift.donationservice.metrics.DonationMetrics.WebhookOutcome;
import com.microlift.donationservice.payments.PaymentGateway;
import com.microlift.donationservice.payments.RazorpayPaymentGateway;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Handles notifications (webhooks) from the payment provider. This is the path that makes
 * a donation count even if the donor closes the browser right after paying.
 *
 * <p>A notification is accepted only with a valid signature over its exact bytes. Each one
 * is recorded under the provider's event ID before it is applied, in the same transaction,
 * so the repeats the provider sends are recognised and ignored, and a notification that
 * fails half-way is retried cleanly on the provider's next attempt.
 */
@Service
public class PaymentWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PaymentWebhookService.class);
    private static final TypeReference<Map<String, Object>> JSON = new TypeReference<>() {
    };

    private final PaymentGateway gateway;
    private final DonationService donations;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PaymentWebhookService(PaymentGateway gateway, DonationService donations, JdbcTemplate jdbc, ObjectMapper json) {
        this.gateway = gateway;
        this.donations = donations;
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param rawBody         the body exactly as received; the signature covers these bytes
     * @param signature       the provider's signature header
     * @param providerEventId the provider's ID for this notification, if it sent one
     * @return what became of it, once committed
     */
    @Transactional
    public WebhookOutcome handle(byte[] rawBody, String signature, String providerEventId) {
        if (!gateway.isValidWebhookSignature(rawBody, signature)) {
            throw new BadCredentialsException("The notification is not signed by the payment provider");
        }
        Map<String, Object> event = json.readValue(rawBody, JSON);
        String type = String.valueOf(event.get("event"));
        String eventId = providerEventId == null || providerEventId.isBlank() ? sha256(rawBody) : providerEventId.trim();
        int firstTime = jdbc.update(
                "INSERT IGNORE INTO payment_events (provider, provider_event_id, event_type, received_at)"
                        + " VALUES (?, ?, ?, UTC_TIMESTAMP(6))",
                gateway.name(), eventId, truncate(type));
        if (firstTime == 0) {
            log.info("Payment notification {} ({}) was already handled", eventId, type);
            return WebhookOutcome.DUPLICATE;
        }
        switch (type) {
            case "payment.captured", "payment.failed" ->
                    donations.applyPaymentReport(RazorpayPaymentGateway.payment(entity(event, "payment")));
            case "refund.processed" -> {
                Map<String, Object> refund = entity(event, "refund");
                donations.applyRefund(String.valueOf(refund.get("payment_id")),
                        refund.get("amount") instanceof Number amount ? amount.longValue() : 0L);
            }
            default -> {
                log.debug("Payment notification of type {} needs no action", type);
                return WebhookOutcome.IGNORED;
            }
        }
        return WebhookOutcome.APPLIED;
    }

    /** Provider notifications carry the object at {@code payload.<name>.entity}. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> entity(Map<String, Object> event, String name) {
        try {
            Map<String, Object> payload = (Map<String, Object>) event.get("payload");
            Map<String, Object> wrapper = (Map<String, Object>) payload.get(name);
            Map<String, Object> entity = (Map<String, Object>) wrapper.get("entity");
            if (entity == null) {
                throw new IllegalArgumentException("The notification has no " + name);
            }
            return entity;
        } catch (ClassCastException | NullPointerException e) {
            throw new IllegalArgumentException("The notification has no " + name);
        }
    }

    private static String truncate(String type) {
        return type.length() > 64 ? type.substring(0, 64) : type;
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
