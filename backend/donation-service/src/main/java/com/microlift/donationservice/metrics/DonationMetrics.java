package com.microlift.donationservice.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The donation service's business numbers, for the dashboards and alerts. Prometheus names:
 * <ul>
 * <li>{@code microlift_donations_total{event}}: donations started, captured, failed (the
 * provider refused the payment), abandoned (nobody paid) and refunded;</li>
 * <li>{@code microlift_payment_webhooks_total{outcome}}: what became of each notification
 * from the payment provider;</li>
 * <li>{@code microlift_payment_mismatches_total}: payments reported for one of our orders
 * that do not match its donation (order, amount or currency), left for a person;</li>
 * <li>{@code microlift_outbox_pending} and {@code microlift_outbox_oldest_age_seconds}:
 * events not yet handed to the broker;</li>
 * <li>{@code microlift_donations_pending_stale}: donations still pending long after the
 * pending-donation job should have settled them;</li>
 * <li>{@code microlift_reconciliation_last_age_seconds}, {@code _discrepancies},
 * {@code _checks_failed}: the last finished reconciliation run.</li>
 * </ul>
 *
 * <p>Counters move only once the change is committed, so a transaction that rolls back counts
 * nothing. Gauges are read from the database every 30 seconds rather than at every scrape:
 * they are right straight after a restart and cost three small queries. Until the first read
 * succeeds, and while there has been no reconciliation run, a gauge has no value (NaN), so no
 * alert fires on a number nobody measured. Times are compared in the database, in UTC, as
 * they are stored.
 */
@Component
public class DonationMetrics {

    private static final Logger log = LoggerFactory.getLogger(DonationMetrics.class);

    /** What happened to a donation. */
    public enum DonationStep {
        STARTED,
        CAPTURED,
        FAILED,
        ABANDONED,
        REFUNDED
    }

    /** What became of a notification from the payment provider. */
    public enum WebhookOutcome {
        /**
         * Read and acted on: a donation was captured, failed or refunded, or already was; or
         * the report was about an order that is not ours or did not match its donation (both
         * logged, and a mismatch counted on its own).
         */
        APPLIED,
        /** Correctly signed, but of a kind that needs nothing done. */
        IGNORED,
        /** Already handled: the provider sent it again. */
        DUPLICATE,
        /** Not signed with our secret: forged, altered on the way, or the secret is wrong. */
        REJECTED,
        /** Signed, but not something we can read. */
        INVALID,
        /** Failed while being applied; the provider will send it again. */
        ERROR
    }

    private final JdbcTemplate jdbc;
    private final long stalePendingSeconds;
    private final Map<DonationStep, Counter> donations = new EnumMap<>(DonationStep.class);
    private final Map<WebhookOutcome, Counter> webhooks = new EnumMap<>(WebhookOutcome.class);
    private final Counter mismatches;
    private volatile double outboxPending = Double.NaN;
    private volatile double outboxOldestAgeSeconds = Double.NaN;
    private volatile double stalePending = Double.NaN;
    private volatile double reconciliationAgeSeconds = Double.NaN;
    private volatile double reconciliationDiscrepancies = Double.NaN;
    private volatile double reconciliationChecksFailed = Double.NaN;

    public DonationMetrics(MeterRegistry registry, JdbcTemplate jdbc,
            @Value("${microlift.metrics.stale-pending-after:90m}") Duration stalePendingAfter) {
        this.jdbc = jdbc;
        this.stalePendingSeconds = stalePendingAfter.toSeconds();
        // Every series exists from the start, at zero, so a rate over it is never "no data".
        for (DonationStep step : DonationStep.values()) {
            donations.put(step, Counter.builder("microlift.donations")
                    .description("Donations started and what became of them")
                    .tag("event", step.name().toLowerCase(Locale.ROOT)).register(registry));
        }
        for (WebhookOutcome outcome : WebhookOutcome.values()) {
            webhooks.put(outcome, Counter.builder("microlift.payment.webhooks")
                    .description("Notifications from the payment provider, by what became of them")
                    .tag("outcome", outcome.name().toLowerCase(Locale.ROOT)).register(registry));
        }
        mismatches = Counter.builder("microlift.payment.mismatches")
                .description("Payments reported for one of our orders that do not match its donation")
                .register(registry);
        Gauge.builder("microlift.outbox.pending", this, metrics -> metrics.outboxPending)
                .description("Events waiting to be handed to the message broker").register(registry);
        Gauge.builder("microlift.outbox.oldest.age", this, metrics -> metrics.outboxOldestAgeSeconds)
                .description("How long the oldest waiting event has waited (0 when none waits)")
                .baseUnit("seconds").register(registry);
        Gauge.builder("microlift.donations.pending.stale", this, metrics -> metrics.stalePending)
                .description("Donations still pending after " + stalePendingAfter + "; the pending-donation job should "
                        + "have settled them")
                .register(registry);
        Gauge.builder("microlift.reconciliation.last.age", this, metrics -> metrics.reconciliationAgeSeconds)
                .description("Time since the last reconciliation run finished").baseUnit("seconds").register(registry);
        Gauge.builder("microlift.reconciliation.last.discrepancies", this,
                        metrics -> metrics.reconciliationDiscrepancies)
                .description("Discrepancies the last finished reconciliation run found").register(registry);
        Gauge.builder("microlift.reconciliation.last.checks.failed", this,
                        metrics -> metrics.reconciliationChecksFailed)
                .description("Comparisons the last finished reconciliation run could not make").register(registry);
    }

    /** Counts a step in a donation's life once the current transaction commits (at once if there is none). */
    public void donation(DonationStep step) {
        afterCommit(donations.get(step)::increment);
    }

    /** Counts a notification. Called outside the transaction that handled it. */
    public void webhook(WebhookOutcome outcome) {
        webhooks.get(outcome).increment();
    }

    /** Counts a payment that does not match its donation, as soon as it is seen. */
    public void paymentMismatch() {
        mismatches.increment();
    }

    /** Reads the gauges from the database. */
    @Scheduled(fixedDelayString = "${microlift.metrics.refresh-interval-ms:30000}", initialDelay = 5_000)
    public void refresh() {
        try {
            jdbc.query("SELECT COUNT(*) AS waiting,"
                            + " COALESCE(TIMESTAMPDIFF(SECOND, MIN(created_at), UTC_TIMESTAMP(6)), 0) AS oldest"
                            + " FROM outbox_events WHERE published_at IS NULL",
                    row -> {
                        outboxPending = row.getLong("waiting");
                        outboxOldestAgeSeconds = Math.max(0, row.getLong("oldest"));
                    });
            Long stale = jdbc.queryForObject("SELECT COUNT(*) FROM donations WHERE status = 'PENDING'"
                    + " AND created_at < TIMESTAMPADD(SECOND, ?, UTC_TIMESTAMP(6))", Long.class, -stalePendingSeconds);
            stalePending = stale == null ? 0 : stale;
            jdbc.query("SELECT TIMESTAMPDIFF(SECOND, finished_at, UTC_TIMESTAMP(6)) AS age, discrepancies,"
                            + " checks_failed FROM reconciliation_runs WHERE finished_at IS NOT NULL"
                            + " ORDER BY finished_at DESC LIMIT 1",
                    row -> {
                        reconciliationAgeSeconds = Math.max(0, row.getLong("age"));
                        reconciliationDiscrepancies = row.getInt("discrepancies");
                        reconciliationChecksFailed = row.getInt("checks_failed");
                    });
        } catch (DataAccessException e) {
            // The database being away shows up in the health check and its own alert; the
            // gauges keep their last values meanwhile.
            log.warn("Business metrics could not be read from the database: {}", e.getMessage());
        }
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
