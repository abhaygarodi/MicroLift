package com.microlift.donationservice.payments;

import java.time.Duration;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

/**
 * Chooses the payment provider. Razorpay is the default and needs its keys; without them
 * the service refuses to start, so it can never silently take "payments" that are not real.
 * The stand-in is used only when explicitly asked for, and never under a production profile.
 */
@Configuration
public class PaymentsConfig {

    private static final Logger log = LoggerFactory.getLogger(PaymentsConfig.class);

    @Bean
    @ConditionalOnProperty(name = "microlift.payments.gateway", havingValue = "razorpay", matchIfMissing = true)
    public PaymentGateway razorpayPaymentGateway(RestClient.Builder builder,
            @Value("${microlift.payments.razorpay.base-url:https://api.razorpay.com}") String baseUrl,
            @Value("${microlift.payments.razorpay.key-id:}") String keyId,
            @Value("${microlift.payments.razorpay.key-secret:}") String keySecret,
            @Value("${microlift.payments.razorpay.webhook-secret:}") String webhookSecret,
            @Value("${microlift.payments.razorpay.connect-timeout:3s}") Duration connectTimeout,
            @Value("${microlift.payments.razorpay.read-timeout:10s}") Duration readTimeout) {
        if (keyId.isBlank() || keySecret.isBlank() || webhookSecret.isBlank()) {
            throw new IllegalStateException("Razorpay is the payment provider but its keys are missing. Set"
                    + " RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET, or for local development"
                    + " without real payments set PAYMENT_GATEWAY=fake.");
        }
        log.info("Payments go through Razorpay in {} mode", keyId.startsWith("rzp_live_") ? "LIVE" : "test");
        return new RazorpayPaymentGateway(builder, baseUrl, keyId, keySecret, webhookSecret, connectTimeout, readTimeout);
    }

    @Bean
    @ConditionalOnProperty(name = "microlift.payments.gateway", havingValue = "fake")
    public PaymentGateway fakePaymentGateway(Environment environment,
            @Value("${microlift.payments.fake.signing-secret:local-development-only}") String signingSecret) {
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(profile -> profile.toLowerCase().startsWith("prod"));
        if (production) {
            throw new IllegalStateException("The stand-in payment provider cannot be used with a production profile.");
        }
        log.warn("PAYMENTS ARE SIMULATED: no money moves. This must never be the case in production.");
        return new FakePaymentGateway(signingSecret);
    }
}
