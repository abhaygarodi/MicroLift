package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.donationservice.entity.ReconciliationRun;
import com.microlift.donationservice.metrics.DonationMetrics;
import com.microlift.donationservice.service.ReconciliationService;
import com.microlift.donationservice.support.IntegrationTestBase;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

/**
 * The numbers the dashboards and alerts are built on: each is checked against what actually
 * happened, and read the way Prometheus reads them.
 */
class BusinessMetricsIT extends IntegrationTestBase {

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private DonationMetrics metrics;

    @Autowired
    private ReconciliationService reconciliation;

    @Value("${local.management.port}")
    private int managementPort;

    @Test
    void everyNotificationIsCountedByWhatBecameOfIt() {
        Map<String, Double> before = webhookCounts();
        double captured = count("microlift.donations", "event", "captured");
        double started = count("microlift.donations", "event", "started");
        double mismatches = meters.get("microlift.payment.mismatches").counter().count();

        Map<String, Object> order = startDonation(newId(), 25_000, donor(newId())).getBody();
        String body = paymentNotification("payment.captured", "pay_" + UUID.randomUUID(), order.get("orderId"), 25_000,
                "captured");
        String eventId = "evt_" + UUID.randomUUID();
        assertThat(deliver(body, eventId).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deliver(body, eventId).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(deliver(body, "evt_" + UUID.randomUUID(), "0".repeat(64)).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        deliver("{\"event\":\"settlement.processed\",\"payload\":{}}", "evt_" + UUID.randomUUID());
        assertThat(deliver("{\"event\":\"payment.captured\",\"payload\":{}}", "evt_" + UUID.randomUUID())
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        Map<String, Object> other = startDonation(newId(), 25_000, donor(newId())).getBody();
        deliver(paymentNotification("payment.captured", "pay_" + UUID.randomUUID(), other.get("orderId"), 100,
                "captured"), "evt_" + UUID.randomUUID());

        Map<String, Double> after = webhookCounts();
        assertThat(after.get("applied") - before.get("applied")).isEqualTo(2);
        assertThat(after.get("duplicate") - before.get("duplicate")).isEqualTo(1);
        assertThat(after.get("rejected") - before.get("rejected")).isEqualTo(1);
        assertThat(after.get("ignored") - before.get("ignored")).isEqualTo(1);
        assertThat(after.get("invalid") - before.get("invalid")).isEqualTo(1);
        assertThat(after.get("error") - before.get("error")).isZero();
        assertThat(count("microlift.donations", "event", "started") - started).isEqualTo(2);
        assertThat(count("microlift.donations", "event", "captured") - captured).isEqualTo(1);
        assertThat(meters.get("microlift.payment.mismatches").counter().count() - mismatches).isEqualTo(1);
    }

    @Test
    void aDonationStillPendingLongAfterItStartedIsCountedAsStale() {
        metrics.refresh();
        double stale = gauge("microlift.donations.pending.stale");
        Object donationId = startDonation(newId(), 12_000, donor(newId())).getBody().get("donationId");

        jdbc.update("UPDATE donations SET created_at = TIMESTAMPADD(HOUR, -2, UTC_TIMESTAMP(6)) WHERE id = ?", donationId);
        metrics.refresh();

        assertThat(gauge("microlift.donations.pending.stale")).isEqualTo(stale + 1);
    }

    @Test
    void theLastReconciliationRunIsReported() {
        ReconciliationRun run = reconciliation.runScheduled(LocalDate.of(1990, 1, 1)).orElseThrow();

        metrics.refresh();

        assertThat(gauge("microlift.reconciliation.last.age")).isBetween(0.0, 120.0);
        assertThat(gauge("microlift.reconciliation.last.discrepancies")).isEqualTo(run.getDiscrepancies());
        assertThat(gauge("microlift.reconciliation.last.checks.failed")).isEqualTo(run.getChecksFailed());
    }

    @Test
    void prometheusReadsThemFromTheManagementPort() {
        metrics.refresh();

        String scraped = RestClient.create("http://localhost:" + managementPort).get().uri("/actuator/prometheus")
                .retrieve().body(String.class);

        assertThat(scraped)
                .contains("microlift_donations_total{application=\"donation-service\",event=\"captured\"}")
                .contains("microlift_payment_webhooks_total{application=\"donation-service\",outcome=\"rejected\"}")
                .contains("microlift_payment_mismatches_total{application=\"donation-service\"}")
                .contains("microlift_outbox_pending{application=\"donation-service\"}")
                .contains("microlift_outbox_oldest_age_seconds{application=\"donation-service\"}")
                .contains("microlift_donations_pending_stale{application=\"donation-service\"}")
                .contains("microlift_reconciliation_last_age_seconds{application=\"donation-service\"}");
    }

    private Map<String, Double> webhookCounts() {
        return Map.of("applied", webhooks("applied"), "duplicate", webhooks("duplicate"), "rejected",
                webhooks("rejected"), "ignored", webhooks("ignored"), "invalid", webhooks("invalid"), "error",
                webhooks("error"));
    }

    private double webhooks(String outcome) {
        return count("microlift.payment.webhooks", "outcome", outcome);
    }

    private double count(String name, String tag, String value) {
        return meters.get(name).tag(tag, value).counter().count();
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }
}
