package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import com.microlift.donationservice.metrics.DonationMetrics;
import com.microlift.donationservice.support.IntegrationTestBase;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * Notifications from the payment provider, and what happens when the message broker is
 * away. The provider may repeat a notification, send them out of order, or send one for a
 * payment the browser never confirmed; a donation must still be counted exactly once.
 */
class PaymentNotificationIT extends IntegrationTestBase {

    @Autowired
    private RabbitMQContainer rabbitContainer;

    @Autowired
    private DonationMetrics metrics;

    @Autowired
    private MeterRegistry meters;

    @Test
    void aPaymentTheBrowserNeverConfirmedIsStillCaptured() {
        Map<String, Object> order = startDonation(newId(), 40_000, donor(newId())).getBody();
        Object donationId = order.get("donationId");
        String paymentId = "pay_" + UUID.randomUUID();

        assertThat(deliver(paymentNotification("payment.captured", paymentId, order.get("orderId"), 40_000, "captured"),
                "evt_" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(statusOf(donationId)).isEqualTo("CAPTURED");
        assertThat(jdbc.queryForMap("SELECT gateway_payment_id, payment_method, fee_minor, tax_minor FROM donations WHERE id = ?",
                donationId)).containsEntry("gateway_payment_id", paymentId).containsEntry("payment_method", "upi")
                .containsEntry("fee_minor", 236L).containsEntry("tax_minor", 36L);
        assertThat(publishedFor(donationId, 1)).singleElement()
                .satisfies(event -> assertThat(event.type()).isEqualTo(EventTopics.DONATION_CAPTURED));
    }

    @Test
    void aRepeatedNotificationChangesNothing() {
        Map<String, Object> order = startDonation(newId(), 15_000, donor(newId())).getBody();
        Object donationId = order.get("donationId");
        String body = paymentNotification("payment.captured", "pay_" + UUID.randomUUID(), order.get("orderId"), 15_000,
                "captured");
        String eventId = "evt_" + UUID.randomUUID();

        for (int delivery = 0; delivery < 5; delivery++) {
            assertThat(deliver(body, eventId).getStatusCode()).isEqualTo(HttpStatus.OK);
        }
        // The same payment reported again under a new event ID is recognised too.
        assertThat(deliver(body, "evt_" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(outboxRowsFor(donationId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_events WHERE provider_event_id = ?", Integer.class,
                eventId)).isEqualTo(1);
    }

    @Test
    void aNotificationWithoutAValidSignatureIsRefusedAndChangesNothing() {
        Map<String, Object> order = startDonation(newId(), 15_000, donor(newId())).getBody();
        Object donationId = order.get("donationId");
        String body = paymentNotification("payment.captured", "pay_forged", order.get("orderId"), 15_000, "captured");

        assertThat(deliver(body, "evt_1", "0".repeat(64)).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(deliver(body, "evt_2", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        // Signed, then altered on the way: the signature no longer covers the bytes.
        String signatureOfOriginal = com.microlift.donationservice.payments.HmacSignatures.sign(body, SIGNING_SECRET);
        assertThat(deliver(body.replace("15000", "1500000"), "evt_3", signatureOfOriginal).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        assertThat(statusOf(donationId)).isEqualTo("PENDING");
        assertThat(outboxRowsFor(donationId)).isZero();
    }

    @Test
    void aPaymentForADifferentAmountOrAnUnknownOrderIsNotApplied() {
        Map<String, Object> order = startDonation(newId(), 15_000, donor(newId())).getBody();
        Object donationId = order.get("donationId");

        assertThat(deliver(paymentNotification("payment.captured", "pay_small", order.get("orderId"), 100, "captured"),
                "evt_" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deliver(paymentNotification("payment.captured", "pay_other", "order_not_ours", 15_000, "captured"),
                "evt_" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deliver("{\"event\":\"settlement.processed\",\"payload\":{}}", "evt_" + UUID.randomUUID())
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(statusOf(donationId)).isEqualTo("PENDING");
        assertThat(outboxRowsFor(donationId)).isZero();
    }

    @Test
    void aFailedPaymentCanStillSucceedOnALaterAttemptButNotTheOtherWayRound() {
        Map<String, Object> order = startDonation(newId(), 20_000, donor(newId())).getBody();
        Object donationId = order.get("donationId");
        Object orderId = order.get("orderId");

        deliver(paymentNotification("payment.failed", "pay_first_try", orderId, 20_000, "failed"), "evt_" + UUID.randomUUID());
        assertThat(statusOf(donationId)).isEqualTo("FAILED");
        assertThat(outboxRowsFor(donationId)).isZero();

        deliver(paymentNotification("payment.captured", "pay_second_try", orderId, 20_000, "captured"),
                "evt_" + UUID.randomUUID());
        assertThat(statusOf(donationId)).isEqualTo("CAPTURED");

        // A late "failed" for the first attempt must not undo the money that did arrive.
        deliver(paymentNotification("payment.failed", "pay_first_try", orderId, 20_000, "failed"), "evt_" + UUID.randomUUID());
        assertThat(statusOf(donationId)).isEqualTo("CAPTURED");
        assertThat(outboxRowsFor(donationId)).isEqualTo(1);
    }

    @Test
    void aFullRefundIsRecordedAndAnnouncedAndAPartialOneIsLeftForAPerson() {
        long campaignId = newId();
        Map<String, Object> refunded = donate(newId(), campaignId, 30_000);
        Map<String, Object> partly = donate(newId(), campaignId, 30_000);

        deliver(refundNotification((String) refunded.get("transactionId"), 30_000), "evt_" + UUID.randomUUID());
        deliver(refundNotification((String) refunded.get("transactionId"), 30_000), "evt_" + UUID.randomUUID());
        deliver(refundNotification((String) partly.get("transactionId"), 10_000), "evt_" + UUID.randomUUID());

        assertThat(statusOf(refunded.get("id"))).isEqualTo("REFUNDED");
        assertThat(statusOf(partly.get("id"))).isEqualTo("CAPTURED");
        assertThat(publishedFor(refunded.get("id"), 2)).extracting(DonationEvent::type)
                .containsExactly(EventTopics.DONATION_CAPTURED, EventTopics.DONATION_REFUNDED);
        assertThat(outboxRowsFor(partly.get("id"))).isEqualTo(1);
        // Money that went back is no longer a donation to the campaign.
        assertThat(getList("/api/v1/donations/campaign/" + campaignId, ADMIN).getBody()).singleElement()
                .satisfies(donation -> assertThat(donation).containsEntry("id", partly.get("id")));
    }

    @Test
    void aDonationCapturedWhileTheBrokerIsAwayIsAnnouncedWhenItReturns() {
        String container = rabbitContainer.getContainerId();
        Object donationId;
        rabbitContainer.getDockerClient().pauseContainerCmd(container).exec();
        try {
            donationId = donate(newId(), newId(), 9_900).get("id");

            // The donation is safely recorded; its event waits in the outbox.
            assertThat(statusOf(donationId)).isEqualTo("CAPTURED");
            pause(Duration.ofSeconds(3));
            assertThat(jdbc.queryForObject(
                    "SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL AND payload LIKE ?", Integer.class,
                    "%\"donationId\":" + donationId + ",%")).isEqualTo(1);
            // And the waiting event shows on the dashboard.
            metrics.refresh();
            assertThat(meters.get("microlift.outbox.pending").gauge().value()).isGreaterThanOrEqualTo(1);
            assertThat(meters.get("microlift.outbox.oldest.age").gauge().value()).isGreaterThanOrEqualTo(0);
        } finally {
            rabbitContainer.getDockerClient().unpauseContainerCmd(container).exec();
        }

        await(() -> jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL", Integer.class) == 0,
                Duration.ofSeconds(60));
        metrics.refresh();
        assertThat(meters.get("microlift.outbox.pending").gauge().value()).isZero();
        assertThat(meters.get("microlift.outbox.oldest.age").gauge().value()).isZero();
        assertThat(publishedFor(donationId, 1)).extracting(DonationEvent::type).contains(EventTopics.DONATION_CAPTURED);
    }
}
