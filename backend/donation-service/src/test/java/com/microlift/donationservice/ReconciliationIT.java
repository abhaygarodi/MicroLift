package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.TestTokens;
import com.microlift.donationservice.entity.ReconciliationFinding;
import com.microlift.donationservice.entity.ReconciliationFinding.Kind;
import com.microlift.donationservice.entity.ReconciliationRun;
import com.microlift.donationservice.payments.FakePaymentGateway;
import com.microlift.donationservice.payments.PaymentGateway;
import com.microlift.donationservice.service.ReconciliationService;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The nightly reconciliation against a real database: it must find what does not add up,
 * must not cry wolf over money that is merely on its way, and must say so when it could
 * not check.
 *
 * <p>Every test class shares one database, so a run also sees what other tests left
 * behind. Each test therefore looks only at the findings about its own campaign.
 */
class ReconciliationIT extends IntegrationTestBase {

    private static final AtomicLong NIGHTS = new AtomicLong();
    private static final String REQUESTER = TestTokens.token(21, "ADMIN");

    @Autowired
    private ReconciliationService reconciliation;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private PaymentGateway gateway;

    @BeforeEach
    void noRunInProgress() {
        // Another test class may have started a run in the background.
        await(() -> runsInProgress() == 0, Duration.ofSeconds(60));
    }

    @AfterEach
    void campaignServiceAndProviderBackToNormal() {
        CAMPAIGN_SERVICE.resetTotals();
        provider().failListPages(0, 0);
    }

    @Test
    void aCampaignWhoseTotalEqualsTheLedgerRaisesNothing() {
        long campaignId = newId();
        donate(newId(), campaignId, 40_000);
        donate(newId(), campaignId, 2_550);

        ReconciliationRun run = run();

        assertThat(findingsAbout(campaignId, run)).isEmpty();
        assertThat(run.getStatus()).isNotEqualTo(ReconciliationRun.Status.RUNNING);
        assertThat(run.getFinishedAt()).isNotNull();
        assertThat(run.getCampaignsChecked()).isPositive();
        assertThat(run.getPaymentsChecked()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void aTotalThatMissedADonationIsReportedWithBothAmounts() {
        long campaignId = newId();
        donate(newId(), campaignId, 40_000);
        donate(newId(), campaignId, 10_000);
        // The campaign service never applied the second donation.
        CAMPAIGN_SERVICE.showsAsRaised(campaignId, 40_000);

        ReconciliationRun run = run();

        assertThat(findingsAbout(campaignId, run)).singleElement().satisfies(finding -> {
            assertThat(finding.getKind()).isEqualTo(Kind.TOTAL_MISMATCH);
            assertThat(finding.getExpectedMinor()).isEqualTo(50_000);
            assertThat(finding.getActualMinor()).isEqualTo(40_000);
            assertThat(finding.getDetail()).contains("40000").contains("50000").contains("dead-letter queue");
        });
        assertThat(run.getStatus()).isEqualTo(ReconciliationRun.Status.DISCREPANCIES);
        assertThat(run.getDiscrepancies()).isPositive();
    }

    @Test
    void aRefundedDonationNoLongerCountsTowardsTheTotal() {
        long campaignId = newId();
        Map<String, Object> donation = donate(newId(), campaignId, 30_000);
        deliver(refundNotification((String) donation.get("transactionId"), 30_000), "evt_" + UUID.randomUUID());
        assertThat(statusOf(donation.get("id"))).isEqualTo("REFUNDED");

        // The campaign went back to zero, as it should: nothing to report.
        assertThat(findingsAbout(campaignId, run())).isEmpty();

        // The campaign still shows the money that went back to the donor.
        CAMPAIGN_SERVICE.showsAsRaised(campaignId, 30_000);
        assertThat(findingsAbout(campaignId, run())).singleElement().satisfies(finding -> {
            assertThat(finding.getKind()).isEqualTo(Kind.TOTAL_MISMATCH);
            assertThat(finding.getExpectedMinor()).isZero();
            assertThat(finding.getActualMinor()).isEqualTo(30_000);
        });
    }

    @Test
    void moneyForACampaignTheCampaignServiceDoesNotHaveIsReported() {
        long campaignId = newId();
        donate(newId(), campaignId, 12_000);
        CAMPAIGN_SERVICE.forgets(campaignId);

        assertThat(findingsAbout(campaignId, run())).singleElement().satisfies(finding -> {
            assertThat(finding.getKind()).isEqualTo(Kind.CAMPAIGN_UNKNOWN);
            assertThat(finding.getExpectedMinor()).isEqualTo(12_000);
            assertThat(finding.getActualMinor()).isNull();
        });
    }

    @Test
    void aTotalThatCatchesUpWhileTheRunLooksAgainIsNotReported() {
        long campaignId = newId();
        donate(newId(), campaignId, 9_000);
        // The event for this donation is still on its way when the run first asks.
        CAMPAIGN_SERVICE.showsAsRaisedOnce(campaignId, 0);

        assertThat(findingsAbout(campaignId, run())).isEmpty();
    }

    @Test
    void whenTheCampaignServiceCannotBeAskedTheRunSaysSoInsteadOfSayingAllIsWell() {
        long campaignId = newId();
        donate(newId(), campaignId, 5_000);
        CAMPAIGN_SERVICE.totalsUnavailable(true);

        ReconciliationRun run = run();

        assertThat(run.getStatus()).isIn(ReconciliationRun.Status.INCOMPLETE, ReconciliationRun.Status.DISCREPANCIES);
        assertThat(run.getChecksFailed()).isPositive();
        assertThat(run.getCampaignsChecked()).isZero();
        assertThat(reconciliation.findingsOf(run.getId()))
                .anySatisfy(finding -> {
                    assertThat(finding.getKind()).isEqualTo(Kind.CHECK_FAILED);
                    assertThat(finding.getDetail()).contains("campaign service could not be asked");
                });
        // The other comparisons were still made.
        assertThat(run.getPaymentsChecked()).isPositive();
    }

    @Test
    void payoutsThatNoLongerFitTheCampaignsMoneyAreReported() {
        long campaignId = newId();
        donate(newId(), campaignId, 50_000);
        Map<String, Object> second = donate(newId(), campaignId, 50_000);
        assertThat(post("/api/v1/payouts", Map.of("campaignId", campaignId, "amountMinor", 80_000), REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        deliver(refundNotification((String) second.get("transactionId"), 50_000), "evt_" + UUID.randomUUID());

        assertThat(findingsAbout(campaignId, run())).singleElement().satisfies(finding -> {
            assertThat(finding.getKind()).isEqualTo(Kind.PAYOUTS_EXCEED_FUNDS);
            assertThat(finding.getExpectedMinor()).isEqualTo(50_000);
            assertThat(finding.getActualMinor()).isEqualTo(80_000);
            assertThat(finding.getDetail()).contains("reject them");
        });
    }

    @Test
    void aCapturedDonationThePaymentProviderDoesNotHaveIsReported() {
        long campaignId = newId();
        Map<String, Object> known = donate(newId(), campaignId, 7_000);
        Map<String, Object> order = startDonation(campaignId, 8_000, donor(newId())).getBody();
        String invented = "pay_" + UUID.randomUUID();
        deliver(paymentNotification("payment.captured", invented, order.get("orderId"), 8_000, "captured"),
                "evt_" + UUID.randomUUID());
        assertThat(statusOf(order.get("donationId"))).isEqualTo("CAPTURED");

        List<ReconciliationFinding> findings = findingsAbout(campaignId, run());

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.getKind()).isEqualTo(Kind.PROVIDER_MISMATCH);
            assertThat(finding.getDonationId()).isEqualTo(((Number) order.get("donationId")).longValue());
            assertThat(finding.getExpectedMinor()).isEqualTo(8_000);
            assertThat(finding.getDetail()).contains(invented);
        });
        assertThat(findings).noneMatch(finding -> finding.getDonationId().equals(((Number) known.get("id")).longValue()));
    }

    @Test
    void everyCapturedDonationIsComparedThroughTheProvidersListAPageAtATime() {
        long campaignId = newId();
        for (int i = 0; i < 5; i++) {
            donate(newId(), campaignId, 1_000 + i);
        }
        FakePaymentGateway provider = (FakePaymentGateway) gateway;
        int lookupsBefore = provider.lookups();

        ReconciliationRun run = run();

        // Every captured donation is compared, however many there are. A payment in the
        // provider's list is not asked about on its own; only the ones the provider does not
        // have are (other tests record notifications for payments they made up).
        List<String> captured = jdbc.queryForList("SELECT gateway_payment_id FROM donations"
                + " WHERE status = 'CAPTURED' AND gateway = 'FAKE' AND gateway_payment_id IS NOT NULL", String.class);
        long unknown = captured.stream().filter(paymentId -> !provider.knows(paymentId)).count();
        assertThat(run.getPaymentsChecked()).isEqualTo(captured.size());
        assertThat(provider.lookups() - lookupsBefore).isEqualTo(unknown);
        assertThat(findingsAbout(campaignId, run)).isEmpty();
    }

    @Test
    void aPageOfTheProvidersListThatDoesNotComeIsAskedForAgain() {
        long campaignId = newId();
        for (int i = 0; i < 5; i++) {
            donate(newId(), campaignId, 2_000 + i);
        }
        FakePaymentGateway provider = provider();
        int lookupsBefore = provider.lookups();
        // The second page fails twice; the third try brings it.
        provider.failListPages(2, 2);

        ReconciliationRun run = run();

        List<String> captured = capturedPaymentIds();
        long unknown = captured.stream().filter(paymentId -> !provider.knows(paymentId)).count();
        assertThat(run.getPaymentsChecked()).isEqualTo(captured.size());
        assertThat(provider.lookups() - lookupsBefore).isEqualTo(unknown);
        assertThat(findingsAbout(campaignId, run)).isEmpty();
        assertThat(providerCheckFailures(run)).isEmpty();
    }

    @Test
    void whenTheProvidersListStopsShortTheDonationsMissingFromItAreAskedAboutOneAtATime() {
        long campaignId = newId();
        for (int i = 0; i < 5; i++) {
            donate(newId(), campaignId, 3_000 + i);
        }
        FakePaymentGateway provider = provider();
        int lookupsBefore = provider.lookups();
        // Only the first page of two payments comes; every later page fails however often it is asked for.
        provider.failListPages(2, Integer.MAX_VALUE);

        ReconciliationRun run = run();

        // Every captured donation is still compared: the ones not on that first page one at a time.
        List<String> captured = capturedPaymentIds();
        assertThat(run.getPaymentsChecked()).isEqualTo(captured.size());
        assertThat(provider.lookups() - lookupsBefore).isBetween(captured.size() - 2, captured.size());
        assertThat(findingsAbout(campaignId, run)).isEmpty();
        assertThat(providerCheckFailures(run)).isEmpty();
    }

    @Test
    void whenTheProviderCannotBeAskedAtAllTheRunSaysSoInsteadOfSayingAllIsWell() {
        long campaignId = newId();
        donate(newId(), campaignId, 4_000);
        // Every page fails, and so does every question about a single payment.
        provider().failListPages(0, Integer.MAX_VALUE);
        provider().failLookups(true);

        ReconciliationRun run;
        try {
            run = run();
        } finally {
            provider().failLookups(false);
        }

        assertThat(run.getChecksFailed()).isPositive();
        assertThat(providerCheckFailures(run)).singleElement().satisfies(detail -> assertThat(detail)
                .contains("could not be compared with the payment provider")
                .contains("read only in part (0 payments)")
                .contains("asking about a payment on its own failed"));
    }

    @Test
    void eventsThatHaveWaitedTooLongToBeSentAreReported() {
        // The publisher sends anything it can see within a moment. This row is written and read
        // inside one transaction that is never committed, so only this run ever sees it.
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            // One event has waited 20 minutes, one only 5. The database's own clock is used, as it runs in UTC.
            String insert = "INSERT INTO outbox_events (event_id, routing_key, payload, created_at)"
                    + " VALUES (?, 'donation.captured', '{}', NOW(6) - INTERVAL ? MINUTE)";
            jdbc.update(insert, UUID.randomUUID().toString(), 20);
            jdbc.update(insert, UUID.randomUUID().toString(), 5);

            ReconciliationRun run = run();

            assertThat(reconciliation.findingsOf(run.getId()))
                    .filteredOn(finding -> finding.getKind() == Kind.EVENTS_NOT_SENT)
                    .singleElement().satisfies(finding -> assertThat(finding.getDetail()).startsWith("1 events"));
            transaction.setRollbackOnly();
        });
    }

    @Test
    void oneNightIsReconciledOnceHoweverManyInstancesStartAtThatMinute() {
        LocalDate night = aNight();

        assertThat(reconciliation.runScheduled(night)).isPresent();
        assertThat(reconciliation.runScheduled(night)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_runs WHERE scheduled_for = ?", Integer.class,
                night)).isEqualTo(1);
    }

    @Test
    void anAdministratorStartsARunAndReadsWhatItFound() {
        long campaignId = newId();
        donate(newId(), campaignId, 6_000);
        CAMPAIGN_SERVICE.showsAsRaised(campaignId, 1_000);

        ResponseEntity<Map<String, Object>> started = post("/api/v1/reconciliation/runs", null, REQUESTER);

        assertThat(started.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(started.getBody()).containsEntry("status", "RUNNING").containsEntry("trigger", "MANUAL")
                .containsEntry("startedBy", 21);
        Object id = started.getBody().get("id");
        await(() -> !"RUNNING".equals(runOf(id).get("status")), Duration.ofSeconds(60));

        Map<String, Object> answer = get("/api/v1/reconciliation/runs/" + id, REQUESTER).getBody();
        assertThat(runOf(id)).containsEntry("status", "DISCREPANCIES");
        assertThat(runOf(id).get("finishedAt")).isNotNull();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> findings = (List<Map<String, Object>>) answer.get("findings");
        assertThat(findings).anySatisfy(finding -> assertThat(finding)
                .containsEntry("kind", "TOTAL_MISMATCH").containsEntry("campaignId", (int) campaignId)
                .containsEntry("expectedMinor", 6_000).containsEntry("actualMinor", 1_000));
        assertThat(getList("/api/v1/reconciliation/runs", REQUESTER).getBody()).first()
                .satisfies(latest -> assertThat(latest).containsEntry("id", id));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_runs WHERE id = ? AND started_by = 21",
                Integer.class, id)).isEqualTo(1);
    }

    @Test
    void aSecondRunIsRefusedWhileOneIsGoing() {
        jdbc.update("INSERT INTO reconciliation_runs (trigger_kind, started_at, status) VALUES ('MANUAL', NOW(6), 'RUNNING')");
        try {
            ResponseEntity<Map<String, Object>> second = post("/api/v1/reconciliation/runs", null, REQUESTER);

            assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
            assertThat((String) second.getBody().get("detail")).contains("already running");
        } finally {
            jdbc.update("DELETE FROM reconciliation_runs WHERE status = 'RUNNING'");
        }
    }

    @Test
    void aRunCutOffByARestartIsClosedByTheNextOne() {
        jdbc.update("INSERT INTO reconciliation_runs (trigger_kind, started_at, status)"
                + " VALUES ('MANUAL', NOW(6) - INTERVAL 7 HOUR, 'RUNNING')");
        Long abandoned = jdbc.queryForObject("SELECT MAX(id) FROM reconciliation_runs WHERE status = 'RUNNING'", Long.class);

        run();

        assertThat(jdbc.queryForObject("SELECT status FROM reconciliation_runs WHERE id = ?", String.class, abandoned))
                .isEqualTo("INCOMPLETE");
    }

    // ---- helpers ----

    private ReconciliationRun run() {
        return reconciliation.runScheduled(aNight()).orElseThrow();
    }

    /** A night no other test uses. */
    private static LocalDate aNight() {
        return LocalDate.of(2001, 1, 1).plusDays(NIGHTS.incrementAndGet());
    }

    private List<ReconciliationFinding> findingsAbout(long campaignId, ReconciliationRun run) {
        return reconciliation.findingsOf(run.getId()).stream()
                .filter(finding -> Long.valueOf(campaignId).equals(finding.getCampaignId())).toList();
    }

    /** What the run says about comparisons with the payment provider it could not make. */
    private List<String> providerCheckFailures(ReconciliationRun run) {
        return reconciliation.findingsOf(run.getId()).stream()
                .filter(finding -> finding.getKind() == Kind.CHECK_FAILED)
                .map(ReconciliationFinding::getDetail)
                .filter(detail -> detail.contains("payment provider")).toList();
    }

    /** The provider's payment IDs of every donation the ledger counts as captured, other tests' too. */
    private List<String> capturedPaymentIds() {
        return jdbc.queryForList("SELECT gateway_payment_id FROM donations"
                + " WHERE status = 'CAPTURED' AND gateway = 'FAKE' AND gateway_payment_id IS NOT NULL", String.class);
    }

    private FakePaymentGateway provider() {
        return (FakePaymentGateway) gateway;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> runOf(Object id) {
        return (Map<String, Object>) get("/api/v1/reconciliation/runs/" + id, REQUESTER).getBody().get("run");
    }

    private int runsInProgress() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_runs WHERE status = 'RUNNING'", Integer.class);
    }
}
