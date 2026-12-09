package com.microlift.donationservice.controller;

import com.microlift.donationservice.metrics.DonationMetrics;
import com.microlift.donationservice.metrics.DonationMetrics.WebhookOutcome;
import com.microlift.donationservice.service.PaymentWebhookService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;

/**
 * Where the payment provider reports what happened to a payment. No access token is used:
 * the caller proves who it is with a signature over the body, checked against a secret only
 * the provider and this service hold.
 */
@RestController
@RequestMapping("/api/v1/webhooks")
@Tag(name = "Webhooks", description = "Notifications from the payment provider")
public class PaymentWebhookController {

    private final PaymentWebhookService webhooks;
    private final DonationMetrics metrics;

    public PaymentWebhookController(PaymentWebhookService webhooks, DonationMetrics metrics) {
        this.webhooks = webhooks;
        this.metrics = metrics;
    }

    @PostMapping("/razorpay")
    @Operation(summary = "Payment notifications from Razorpay; 401 unless correctly signed")
    @SecurityRequirements
    public void razorpay(@RequestBody byte[] rawBody,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId) {
        // Counted here, outside the transaction, so an outcome is counted only once it is final.
        try {
            metrics.webhook(webhooks.handle(rawBody, signature, eventId));
        } catch (BadCredentialsException e) {
            metrics.webhook(WebhookOutcome.REJECTED);
            throw e;
        } catch (IllegalArgumentException | JacksonException e) {
            metrics.webhook(WebhookOutcome.INVALID);
            throw e;
        } catch (RuntimeException e) {
            metrics.webhook(WebhookOutcome.ERROR);
            throw e;
        }
    }
}
