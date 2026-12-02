package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.EventTopics;
import com.microlift.donationservice.service.PendingDonationReconciler;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;

/**
 * Donations whose payment the service never heard about: the donor paid and closed the
 * tab, and no notification arrived. The job that asks the provider must settle them, and
 * must leave alone what is still in progress.
 */
class PendingDonationIT extends IntegrationTestBase {

    @Autowired
    private PendingDonationReconciler reconciler;

    @Test
    void aPaidDonationThatWasNeverConfirmedIsCapturedByAskingTheProvider() {
        long campaignId = newId();
        String donor = donor(newId());
        Map<String, Object> order = startDonation(campaignId, 75_000, donor).getBody();
        Object donationId = order.get("donationId");
        Map<String, Object> checkout = pay(order.get("orderId"), donor);
        // The browser never calls confirm and no notification arrives.
        assertThat(statusOf(donationId)).isEqualTo("PENDING");
        waitedFor(donationId, "20 MINUTE");

        reconciler.run();

        assertThat(statusOf(donationId)).isEqualTo("CAPTURED");
        assertThat(jdbc.queryForObject("SELECT gateway_payment_id FROM donations WHERE id = ?", String.class, donationId))
                .isEqualTo(checkout.get("paymentId"));
        // The campaign is told exactly once, also if the job runs again or the confirmation turns up late.
        reconciler.run();
        assertThat(confirm(checkout, donor).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(publishedFor(donationId, 1)).singleElement()
                .satisfies(event -> assertThat(event.type()).isEqualTo(EventTopics.DONATION_CAPTURED));
        assertThat(outboxRowsFor(donationId)).isEqualTo(1);
    }

    @Test
    void anOrderNobodyPaidKeepsWaitingAndIsClosedAfterAnHour() {
        long campaignId = newId();
        String donor = donor(newId());
        Map<String, Object> order = startDonation(campaignId, 20_000, donor).getBody();
        Object donationId = order.get("donationId");

        waitedFor(donationId, "20 MINUTE");
        reconciler.run();
        assertThat(statusOf(donationId)).isEqualTo("PENDING");

        waitedFor(donationId, "61 MINUTE");
        reconciler.run();
        assertThat(statusOf(donationId)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT failure_reason FROM donations WHERE id = ?", String.class, donationId))
                .contains("No payment was completed");
        assertThat(outboxRowsFor(donationId)).isZero();

        // The donor comes back to the open checkout and pays after all: the money still counts.
        assertThat(confirm(pay(order.get("orderId"), donor), donor).getBody()).containsEntry("status", "CAPTURED");
        assertThat(statusOf(donationId)).isEqualTo("CAPTURED");
        assertThat(publishedFor(donationId, 1)).hasSize(1);
    }

    @Test
    void aDonationStillInProgressIsLeftAlone() {
        String donor = donor(newId());
        Map<String, Object> order = startDonation(newId(), 30_000, donor).getBody();
        pay(order.get("orderId"), donor);

        // Paid a moment ago: the confirmation or the notification is probably on its way.
        reconciler.run();

        assertThat(statusOf(order.get("donationId"))).isEqualTo("PENDING");
    }

    /** Makes a donation look as if it was started that long ago. */
    private void waitedFor(Object donationId, String interval) {
        jdbc.update("UPDATE donations SET created_at = NOW(6) - INTERVAL " + interval + " WHERE id = ?", donationId);
    }
}
