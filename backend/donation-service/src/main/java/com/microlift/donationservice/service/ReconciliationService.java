package com.microlift.donationservice.service;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.client.CampaignClient;
import com.microlift.donationservice.client.CampaignClient.RaisedTotal;
import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.entity.ReconciliationFinding;
import com.microlift.donationservice.entity.ReconciliationFinding.Kind;
import com.microlift.donationservice.entity.ReconciliationRun;
import com.microlift.donationservice.payments.PaymentGateway;
import com.microlift.donationservice.payments.PaymentGateway.GatewayPayment;
import com.microlift.donationservice.payments.PaymentGateway.PaymentState;
import com.microlift.donationservice.repository.DonationRepository;
import com.microlift.donationservice.repository.OutboxEventRepository;
import com.microlift.donationservice.repository.ReconciliationFindingRepository;
import com.microlift.donationservice.repository.ReconciliationRunRepository;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks that the books add up. It changes no money and repairs nothing: it compares, and
 * writes down what it finds for a person to act on.
 *
 * <p>Four comparisons are made in every run:
 * <ol>
 * <li><b>Campaign totals.</b> What each campaign shows as raised must equal what the ledger
 * holds for it (donations captured and not refunded).</li>
 * <li><b>Events.</b> No event may have been waiting to be sent for a long time.</li>
 * <li><b>Payouts.</b> What was paid out or is set aside for a campaign must not exceed what
 * it received after the provider's fees.</li>
 * <li><b>The payment provider.</b> Every donation captured in the last days must be a
 * captured, unrefunded payment of the same amount at the provider. The provider's payments
 * are read as a list, a page at a time, so a busy day costs a few calls, not one per
 * donation.</li>
 * </ol>
 *
 * <p>Money is in motion while this runs, so a total that differs is looked at again after a
 * pause and reported only if the ledger stood still in between and the total still differs.
 * A comparison that cannot be made (a service is down) is reported as such; it never
 * counts as "everything is fine".
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    /** How many campaigns are compared at a time; the campaign service accepts no more per call. */
    private static final int PAGE = 200;
    /** A campaign that differs is looked at again up to this many times before the run gives up on it. */
    private static final int CONFIRM_ROUNDS = 3;
    /** A run stores this many discrepancies at most. It keeps counting beyond that. */
    static final int MAX_STORED_FINDINGS = 500;
    /**
     * And this many comparisons that could not be made, counted apart, so that a flood of
     * discrepancies never hides why a comparison could not be made.
     */
    static final int MAX_STORED_CHECK_FAILURES = 100;
    /** After this many answers in a row that did not come, the provider is taken to be down. */
    private static final int PROVIDER_GIVE_UP_AFTER = 5;
    /** A page of the provider's list that does not come is asked for this many times in all. */
    private static final int PROVIDER_PAGE_TRIES = 3;
    /**
     * At most this many donations are asked about one at a time in a run. With the provider's
     * whole list read, only the few it lacks are; when the list stops short, this keeps the run
     * from asking about every donation and running into the provider's rate limit.
     */
    private static final int MAX_SINGLE_LOOKUPS = 2_000;
    /** A run still marked as running after this long was cut off by a restart. */
    private static final Duration ABANDONED_AFTER = Duration.ofHours(6);
    /** How many donations of the ledger are compared with the provider at a time. */
    private static final int LEDGER_PAGE = 500;
    /**
     * A payment is created at the provider before it is captured, usually moments before. The
     * provider's list is read from this much earlier than the window, so a payment captured
     * inside the window but created just before it is in the list too.
     */
    private static final Duration CREATED_BEFORE_CAPTURE = Duration.ofDays(1);

    private static final String LEDGER_SUM =
            "COALESCE(SUM(CASE WHEN status = 'CAPTURED' THEN amount_minor ELSE 0 END), 0)";

    private final ReconciliationRunRepository runs;
    private final ReconciliationFindingRepository findings;
    private final DonationRepository donations;
    private final OutboxEventRepository outbox;
    private final CampaignClient campaigns;
    private final PaymentGateway gateway;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final AuditLog audit;
    private final Duration confirmAfter;
    private final Duration outboxStaleAfter;
    private final Duration providerWindow;
    private final int providerPage;
    private final Duration providerRetryPause;
    /** One run at a time, away from the threads that publish events and answer requests. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "reconciliation");
        thread.setDaemon(true);
        return thread;
    });

    public ReconciliationService(ReconciliationRunRepository runs, ReconciliationFindingRepository findings,
            DonationRepository donations, OutboxEventRepository outbox, CampaignClient campaigns, PaymentGateway gateway,
            JdbcTemplate jdbc, PlatformTransactionManager transactionManager, AuditLog audit,
            @Value("${microlift.reconciliation.confirm-after:30s}") Duration confirmAfter,
            @Value("${microlift.reconciliation.outbox-stale-after:15m}") Duration outboxStaleAfter,
            @Value("${microlift.reconciliation.provider-window:48h}") Duration providerWindow,
            @Value("${microlift.reconciliation.provider-page-size:100}") int providerPage,
            @Value("${microlift.reconciliation.provider-retry-pause:2s}") Duration providerRetryPause) {
        this.runs = runs;
        this.findings = findings;
        this.donations = donations;
        this.outbox = outbox;
        this.campaigns = campaigns;
        this.gateway = gateway;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.audit = audit;
        this.confirmAfter = confirmAfter;
        this.outboxStaleAfter = outboxStaleAfter;
        this.providerWindow = providerWindow;
        this.providerPage = Math.clamp(providerPage, 1, PaymentGateway.MAX_PAGE);
        this.providerRetryPause = providerRetryPause;
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    // ---- starting a run ----

    /**
     * The nightly run for one night, started in the background. Every instance of the
     * service calls this at the same minute; the night is claimed in the database, so one
     * of them runs and the others do nothing.
     */
    public void startScheduled(LocalDate night) {
        claim(night).ifPresent(run -> worker.execute(() -> complete(run.getId())));
    }

    /** As {@link #startScheduled}, but returns when the run has finished. Empty if the night was already taken. */
    public Optional<ReconciliationRun> runScheduled(LocalDate night) {
        return claim(night).map(run -> complete(run.getId()));
    }

    /** A run an administrator asked for, started in the background. Refused while another run is going. */
    public ReconciliationRun startManual(CurrentUser admin) {
        Instant now = Instant.now();
        if (runs.existsByStatusAndStartedAtAfter(ReconciliationRun.Status.RUNNING, now.minus(ABANDONED_AFTER))) {
            throw new ConflictException("A reconciliation is already running. Wait for it to finish.");
        }
        ReconciliationRun run = transaction.execute(status -> {
            ReconciliationRun started = runs.save(
                    new ReconciliationRun(ReconciliationRun.Trigger.MANUAL, null, admin.id(), now));
            audit.record(admin, "RECONCILIATION_STARTED", "RECONCILIATION_RUN", started.getId(), "manual");
            return started;
        });
        worker.execute(() -> complete(run.getId()));
        return run;
    }

    public List<ReconciliationRun> latest() {
        return runs.findTop30ByOrderByIdDesc();
    }

    public ReconciliationRun find(long runId) {
        return runs.findById(runId).orElseThrow(() -> new ResourceNotFoundException("Reconciliation run not found"));
    }

    public List<ReconciliationFinding> findingsOf(long runId) {
        return findings.findByRunIdOrderByIdAsc(runId);
    }

    private Optional<ReconciliationRun> claim(LocalDate night) {
        try {
            return Optional.of(runs.saveAndFlush(
                    new ReconciliationRun(ReconciliationRun.Trigger.SCHEDULED, night, null, Instant.now())));
        } catch (DataIntegrityViolationException alreadyTaken) {
            return Optional.empty();
        }
    }

    // ---- the run ----

    private ReconciliationRun complete(long runId) {
        Report report = new Report();
        check("the campaign totals", report, () -> compareTotals(report));
        check("the events waiting to be sent", report, () -> lookForUnsentEvents(report));
        check("the payouts", report, () -> lookForOverdrawnCampaigns(report));
        check("the payment provider", report, () -> compareWithProvider(report));

        ReconciliationRun finished = transaction.execute(status -> {
            Instant now = Instant.now();
            runs.closeAbandoned(now.minus(ABANDONED_AFTER), now);
            ReconciliationRun run = runs.findById(runId).orElseThrow();
            run.setFinishedAt(now);
            run.setCampaignsChecked(report.campaignsChecked);
            run.setPaymentsChecked(report.paymentsChecked);
            run.setDiscrepancies(report.discrepancies);
            run.setChecksFailed(report.checksFailed);
            run.setStatus(report.discrepancies > 0 ? ReconciliationRun.Status.DISCREPANCIES
                    : report.checksFailed > 0 ? ReconciliationRun.Status.INCOMPLETE : ReconciliationRun.Status.OK);
            findings.saveAll(report.stored.stream().map(finding -> finding.in(runId)).toList());
            return run;
        });
        if (finished.getStatus() == ReconciliationRun.Status.OK) {
            log.info("Reconciliation run {} found nothing wrong: {} campaigns and {} payments compared", runId,
                    report.campaignsChecked, report.paymentsChecked);
        } else {
            // An error on purpose: this line is what the alert in production is built on.
            log.error("Reconciliation run {} ended as {}: {} discrepancies, {} comparisons that could not be made."
                    + " See GET /api/v1/reconciliation/runs/{}", runId, finished.getStatus(), report.discrepancies,
                    report.checksFailed, runId);
        }
        return finished;
    }

    /** One comparison failing must not lose the others, and must never read as "nothing wrong". */
    private static void check(String what, Report report, Runnable comparison) {
        try {
            comparison.run();
        } catch (RuntimeException e) {
            log.warn("Reconciliation could not compare {}", what, e);
            report.failed(null, "Comparing " + what + " failed: " + reason(e));
        }
    }

    // ---- 1. campaign totals ----

    private void compareTotals(Report report) {
        long after = 0;
        while (true) {
            Map<Long, Long> ledger = ledgerAfter(after);
            if (ledger.isEmpty()) {
                return;
            }
            Long first = ledger.keySet().iterator().next();
            for (Long id : ledger.keySet()) {
                after = id;
            }
            Map<Long, Long> suspects;
            try {
                suspects = differing(ledger, totalsOf(ledger.keySet()), report, false);
                for (int round = 0; round < CONFIRM_ROUNDS && !suspects.isEmpty(); round++) {
                    pause(confirmAfter);
                    // The ledger is read again and compared with what it was: only a total that
                    // still differs from a ledger that stood still is a discrepancy.
                    Map<Long, Long> before = suspects;
                    Map<Long, Long> now = ledgerOf(before.keySet());
                    Map<Long, Long> stood = new LinkedHashMap<>();
                    Map<Long, Long> moved = new LinkedHashMap<>();
                    now.forEach((id, sum) -> (sum.equals(before.get(id)) ? stood : moved).put(id, sum));
                    Map<Long, RaisedTotal> totals = totalsOf(before.keySet());
                    differing(stood, totals, report, true);
                    suspects = differing(moved, totals, report, false);
                }
            } catch (RuntimeException e) {
                report.failed(null, "The campaign service could not be asked for its totals, so campaigns from ID "
                        + first + " on were not compared: " + reason(e));
                return;
            }
            report.campaignsChecked += ledger.size() - suspects.size();
            suspects.keySet().forEach(id -> report.failed(id,
                    "Donations kept arriving for this campaign during the run, so its total was not compared."));
        }
    }

    /**
     * The campaigns whose total differs from the ledger. With {@code report}, each one is
     * written down as a finding; without, they are returned to be looked at again.
     */
    private static Map<Long, Long> differing(Map<Long, Long> ledger, Map<Long, RaisedTotal> totals, Report report,
            boolean confirmed) {
        Map<Long, Long> differing = new LinkedHashMap<>();
        ledger.forEach((id, sum) -> {
            RaisedTotal total = totals.get(id);
            if (total != null && total.raisedMinor() == sum) {
                return;
            }
            differing.put(id, sum);
            if (!confirmed) {
                return;
            }
            if (total == null) {
                report.add(new ReconciliationFinding(Kind.CAMPAIGN_UNKNOWN, id, null, sum, null,
                        "The ledger holds donations for this campaign, but the campaign service has no such campaign."));
            } else {
                String hint = total.appliedMinor() == total.raisedMinor()
                        ? " A donation event is missing or waiting: look at the outbox and at the dead-letter queue."
                        : " The total also differs from the events applied to it.";
                report.add(new ReconciliationFinding(Kind.TOTAL_MISMATCH, id, null, sum, total.raisedMinor(),
                        "The campaign shows " + total.raisedMinor() + " paise raised and the ledger holds " + sum
                                + ". The donation events the campaign service has applied add up to "
                                + total.appliedMinor() + "." + hint));
            }
        });
        return differing;
    }

    private Map<Long, Long> ledgerAfter(long campaignId) {
        return sums("SELECT campaign_id, " + LEDGER_SUM + " FROM donations"
                + " WHERE status IN ('CAPTURED', 'REFUNDED') AND campaign_id > ?"
                + " GROUP BY campaign_id ORDER BY campaign_id LIMIT " + PAGE, campaignId);
    }

    private Map<Long, Long> ledgerOf(Collection<Long> campaignIds) {
        String placeholders = String.join(", ", Collections.nCopies(campaignIds.size(), "?"));
        return sums("SELECT campaign_id, " + LEDGER_SUM + " FROM donations"
                + " WHERE status IN ('CAPTURED', 'REFUNDED') AND campaign_id IN (" + placeholders + ")"
                + " GROUP BY campaign_id ORDER BY campaign_id", campaignIds.toArray());
    }

    private Map<Long, Long> sums(String sql, Object... arguments) {
        Map<Long, Long> sums = new LinkedHashMap<>();
        jdbc.query(sql, row -> {
            sums.put(row.getLong(1), row.getLong(2));
        }, arguments);
        return sums;
    }

    private Map<Long, RaisedTotal> totalsOf(Collection<Long> campaignIds) {
        Map<Long, RaisedTotal> totals = new LinkedHashMap<>();
        campaigns.raisedTotals(campaignIds).forEach(total -> totals.put(total.campaignId(), total));
        return totals;
    }

    // ---- 2. events that were never sent ----

    private void lookForUnsentEvents(Report report) {
        long waiting = outbox.countByPublishedAtIsNullAndCreatedAtBefore(Instant.now().minus(outboxStaleAfter));
        if (waiting > 0) {
            report.add(new ReconciliationFinding(Kind.EVENTS_NOT_SENT, null, null, null, null,
                    waiting + " events have been waiting to be sent for more than " + outboxStaleAfter.toMinutes()
                            + " minutes. Campaign totals and emails are behind until the message broker takes them."));
        }
    }

    // ---- 3. payouts against the money that is there ----

    private void lookForOverdrawnCampaigns(Report report) {
        jdbc.query("""
                SELECT p.campaign_id,
                       (SELECT COALESCE(SUM(d.amount_minor - d.fee_minor), 0) FROM donations d
                        WHERE d.campaign_id = p.campaign_id AND d.status = 'CAPTURED') AS net,
                       COALESCE(SUM(CASE WHEN p.status = 'PROCESSED' THEN p.amount_minor ELSE 0 END), 0) AS paid,
                       COALESCE(SUM(CASE WHEN p.status <> 'PROCESSED' THEN p.amount_minor ELSE 0 END), 0) AS waiting
                FROM payouts p
                WHERE p.campaign_id IS NOT NULL AND p.status IN ('PENDING', 'APPROVED', 'PROCESSED')
                GROUP BY p.campaign_id
                HAVING paid + waiting > net
                ORDER BY p.campaign_id""", row -> {
                    long net = row.getLong(2);
                    long paid = row.getLong(3);
                    long waiting = row.getLong(4);
                    String what = paid > net
                            ? "More was paid out than the campaign has: a donation was refunded after the payout."
                            : "Payouts waiting no longer fit: reject them and request what the campaign still has.";
                    report.add(new ReconciliationFinding(Kind.PAYOUTS_EXCEED_FUNDS, row.getLong(1), null, net,
                            paid + waiting, "The campaign has " + net + " paise after fees. Payouts paid: " + paid
                                    + ", requested or approved: " + waiting + ". " + what));
                });
    }

    // ---- 4. what the payment provider says ----

    private void compareWithProvider(Report report) {
        Instant until = Instant.now();
        Instant since = until.minus(providerWindow);
        ProviderList list = providerPayments(since.minus(CREATED_BEFORE_CAPTURE), until);
        Map<String, GatewayPayment> atProvider = list.payments();
        // Each donation the ledger counts as captured in the window, a page at a time. One that
        // is not in the provider's list is asked about on its own: it may have been created
        // before the list begins, the list may have stopped short, or the provider may not have
        // it at all.
        int unanswered = 0;
        int asked = 0;
        int inARow = 0;
        String lastReason = "";
        long afterId = 0;
        while (true) {
            List<Donation> page = donations.findByStatusAndGatewayAndCapturedAtBetweenAndIdGreaterThanOrderByIdAsc(
                    Donation.Status.CAPTURED, gateway.name(), since, until, afterId, Limit.of(LEDGER_PAGE));
            if (page.isEmpty()) {
                break;
            }
            afterId = page.getLast().getId();
            for (Donation donation : page) {
                if (donation.getGatewayPaymentId() == null) {
                    continue;
                }
                Optional<GatewayPayment> payment = Optional.ofNullable(atProvider.get(donation.getGatewayPaymentId()));
                if (payment.isEmpty()) {
                    if (inARow >= PROVIDER_GIVE_UP_AFTER || asked >= MAX_SINGLE_LOOKUPS) {
                        unanswered++;
                        continue;
                    }
                    asked++;
                    try {
                        payment = gateway.findPayment(donation.getGatewayPaymentId());
                        inARow = 0;
                    } catch (RuntimeException e) {
                        unanswered++;
                        inARow++;
                        lastReason = reason(e);
                        continue;
                    }
                }
                report.paymentsChecked++;
                Optional<GatewayPayment> found = payment;
                disagreement(donation, found).ifPresent(why -> report.add(new ReconciliationFinding(
                        Kind.PROVIDER_MISMATCH, donation.getCampaignId(), donation.getId(), donation.getAmountMinor(),
                        found.map(GatewayPayment::amountMinor).orElse(null), why)));
            }
        }
        if (unanswered > 0) {
            List<String> why = new ArrayList<>();
            if (list.failure() != null) {
                why.add("its list of payments could be read only in part (" + atProvider.size() + " payments): "
                        + list.failure());
            }
            if (asked >= MAX_SINGLE_LOOKUPS) {
                why.add("a run asks about at most " + MAX_SINGLE_LOOKUPS + " payments one at a time");
            }
            if (!lastReason.isEmpty()) {
                why.add("asking about a payment on its own failed: " + lastReason);
            }
            report.failed(null, unanswered + " captured donations could not be compared with the payment provider. "
                    + String.join("; ", why) + ".");
        }
    }

    /**
     * Every payment the provider created in the time range, by ID, read a page at a time. A
     * page that still does not come after a few tries ends the list there: what was read is
     * kept, and the donations it lacks are asked about one at a time.
     */
    private ProviderList providerPayments(Instant from, Instant to) {
        Map<String, GatewayPayment> payments = new HashMap<>();
        for (int skip = 0; ; skip += providerPage) {
            List<GatewayPayment> page;
            try {
                page = providerPage(from, to, skip);
            } catch (RuntimeException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw e; // the service is stopping, not the provider failing
                }
                log.warn("The payment provider's list of payments stops after {} payments: {}", payments.size(), reason(e));
                return new ProviderList(payments, reason(e));
            }
            page.forEach(payment -> payments.put(payment.id(), payment));
            if (page.size() < providerPage) {
                return new ProviderList(payments, null);
            }
        }
    }

    /** One page of the provider's list, asked for again after a growing pause if it does not come. */
    private List<GatewayPayment> providerPage(Instant from, Instant to, int skip) {
        for (int attempt = 1; ; attempt++) {
            try {
                return gateway.paymentsCreated(from, to, skip, providerPage);
            } catch (RuntimeException e) {
                if (attempt >= PROVIDER_PAGE_TRIES) {
                    throw e;
                }
                pause(providerRetryPause.multipliedBy(attempt));
            }
        }
    }

    /** The provider's payments by ID, and why the list stops short, if it does. */
    private record ProviderList(Map<String, GatewayPayment> payments, String failure) {
    }

    /** Why the provider's view of a payment contradicts a captured donation; empty if it does not. */
    static Optional<String> disagreement(Donation donation, Optional<GatewayPayment> found) {
        if (found.isEmpty()) {
            return Optional.of("The ledger has this donation as captured, but the payment provider has no payment "
                    + donation.getGatewayPaymentId() + ".");
        }
        GatewayPayment payment = found.get();
        if (payment.state() != PaymentState.CAPTURED) {
            return Optional.of("The ledger has this donation as captured; the payment provider reports the payment as "
                    + payment.state() + "."
                    + (payment.state() == PaymentState.REFUNDED ? " A refund notification may have been missed." : ""));
        }
        if (payment.amountMinor() != donation.getAmountMinor()
                || (payment.currency() != null && !payment.currency().equalsIgnoreCase(donation.getCurrency()))) {
            return Optional.of("The payment provider took " + payment.amountMinor() + " " + payment.currency()
                    + "; the ledger says " + donation.getAmountMinor() + " " + donation.getCurrency() + ".");
        }
        if (payment.refundedMinor() > 0) {
            return Optional.of("The payment provider has refunded " + payment.refundedMinor()
                    + " paise of this payment; the ledger still counts all of it.");
        }
        if (payment.orderId() != null && donation.getGatewayOrderId() != null
                && !payment.orderId().equals(donation.getGatewayOrderId())) {
            return Optional.of("The payment provider has this payment under order " + payment.orderId()
                    + ", not " + donation.getGatewayOrderId() + ".");
        }
        return Optional.empty();
    }

    // ---- helpers ----

    private static String reason(RuntimeException e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return message.length() <= 200 ? message : message.substring(0, 200);
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The reconciliation was interrupted", e);
        }
    }

    /** What one run has found so far. */
    static final class Report {
        final List<ReconciliationFinding> stored = new ArrayList<>();
        private int campaignsChecked;
        private int paymentsChecked;
        private int discrepancies;
        private int checksFailed;

        void add(ReconciliationFinding finding) {
            if (finding.getKind().isDiscrepancy()) {
                if (discrepancies++ < MAX_STORED_FINDINGS) {
                    stored.add(finding);
                }
            } else if (checksFailed++ < MAX_STORED_CHECK_FAILURES) {
                stored.add(finding);
            }
        }

        void failed(Long campaignId, String why) {
            add(new ReconciliationFinding(Kind.CHECK_FAILED, campaignId, null, null, null, why));
        }
    }
}
