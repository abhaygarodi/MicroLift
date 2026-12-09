package com.microlift.donationservice.service;

import com.microlift.common.audit.AuditLog;
import com.microlift.common.error.ConflictException;
import com.microlift.common.error.ResourceNotFoundException;
import com.microlift.common.events.EventTopics;
import com.microlift.common.events.PayoutEvent;
import com.microlift.common.money.Paise;
import com.microlift.common.security.CurrentUser;
import com.microlift.donationservice.client.CampaignClient;
import com.microlift.donationservice.dto.CampaignFunds;
import com.microlift.donationservice.entity.OutboxEvent;
import com.microlift.donationservice.entity.Payout;
import com.microlift.donationservice.repository.OutboxEventRepository;
import com.microlift.donationservice.repository.PayoutRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Paying a campaign's money out to its beneficiary.
 *
 * <p>Three rules hold whatever happens:
 * <ol>
 * <li>A payout belongs to one campaign and can never exceed the money that campaign
 * actually has: donations captured and not refunded, less what the payment provider kept,
 * less every other payout that is paid, approved or waiting.</li>
 * <li>Two administrators are needed: the one who approves is never the one who requested.</li>
 * <li>"Paid" is recorded only with the bank's reference of the transfer.</li>
 * </ol>
 *
 * <p>Requests and approvals for one campaign are decided one after the other: each locks
 * the campaign's row in {@code campaign_fund_locks} before it works out what is available.
 * These transactions read committed data, so the sums are those of the moment the lock
 * was obtained, not of an earlier snapshot.
 */
@Service
public class PayoutService {

    /** A campaign must have been approved by an administrator before its money can leave. */
    private static final Set<String> PAYABLE_CAMPAIGN_STATES = Set.of("ACTIVE", "COMPLETED");

    private final PayoutRepository payouts;
    private final CampaignClient campaigns;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final AuditLog audit;
    private final OutboxEventRepository outbox;
    private final ObjectMapper json;

    public PayoutService(PayoutRepository payouts, CampaignClient campaigns, JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager, AuditLog audit, OutboxEventRepository outbox,
            ObjectMapper json) {
        this.payouts = payouts;
        this.campaigns = campaigns;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.audit = audit;
        this.outbox = outbox;
        this.json = json;
    }

    /**
     * Asks for part of a campaign's money to be paid to its beneficiary. The amount is set
     * aside at once, so later requests cannot spend it a second time.
     */
    public Payout request(CurrentUser admin, long campaignId, long amountMinor) {
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("Amount must be greater than zero");
        }
        CampaignClient.DonatableCampaign campaign = campaigns.get(campaignId);
        if (!PAYABLE_CAMPAIGN_STATES.contains(campaign.status())) {
            throw new ConflictException("Only an approved campaign can be paid out");
        }
        if (campaign.beneficiaryId() == null) {
            throw new ConflictException("This campaign has no beneficiary to pay");
        }
        return underCampaignLock(campaignId, () -> {
            long available = fundsOf(campaignId).availableMinor();
            if (amountMinor > available) {
                throw new ConflictException("Only ₹" + rupees(Math.max(available, 0))
                        + " of this campaign's money is available for a payout");
            }
            Payout payout = payouts.save(Payout.builder()
                    .campaignId(campaignId).beneficiaryId(campaign.beneficiaryId())
                    .amountMinor(amountMinor).currency(Paise.CURRENCY)
                    .status(Payout.Status.PENDING).requestedBy(admin.id())
                    .build());
            audit.record(admin, "PAYOUT_REQUESTED", "PAYOUT", payout.getId(),
                    "campaignId=" + campaignId + " amountMinor=" + amountMinor);
            return payout;
        });
    }

    /** The second administrator's approval. The money is checked again: a donation may have been refunded since. */
    public Payout approve(CurrentUser admin, long payoutId) {
        Long campaignId = campaignOf(payoutId);
        if (campaignId == null) {
            throw new ConflictException(
                    "This payout was recorded before payouts were tied to a campaign and cannot be approved");
        }
        return underCampaignLock(campaignId, () -> {
            Payout payout = locked(payoutId);
            if (payout.getStatus() != Payout.Status.PENDING) {
                throw new ConflictException("Only a pending payout can be approved");
            }
            if (admin.is(payout.getRequestedBy())) {
                throw new ConflictException(
                        "A payout must be approved by a different administrator than the one who requested it");
            }
            // The payout is already counted as set aside, so "available" below zero means it no longer fits.
            if (fundsOf(campaignId).availableMinor() < 0) {
                throw new ConflictException("The campaign no longer has enough money for this payout."
                        + " Reject it and request a smaller one.");
            }
            payout.setStatus(Payout.Status.APPROVED);
            payout.setApprovedBy(admin.id());
            payout.setApprovedAt(Instant.now());
            audit.record(admin, "PAYOUT_APPROVED", "PAYOUT", payoutId,
                    "campaignId=" + campaignId + " amountMinor=" + payout.getAmountMinor());
            return payout;
        });
    }

    /** Records that the bank transfer of an approved payout was made. */
    public Payout markPaid(CurrentUser admin, long payoutId, String bankReference) {
        String reference = bankReference.trim();
        return transaction.execute(status -> {
            Payout payout = locked(payoutId);
            if (payout.getStatus() != Payout.Status.APPROVED) {
                throw new ConflictException("Only an approved payout can be marked as paid");
            }
            if (payouts.existsByTransactionReference(reference)) {
                throw new ConflictException("This bank reference is already recorded for another payout");
            }
            payout.setStatus(Payout.Status.PROCESSED);
            payout.setTransactionReference(reference);
            payout.setPaidBy(admin.id());
            payout.setProcessedAt(Instant.now());
            audit.record(admin, "PAYOUT_PAID", "PAYOUT", payoutId, "amountMinor=" + payout.getAmountMinor());
            announcePaid(payout);
            return payout;
        });
    }

    /**
     * Writes the payout.paid event in the transaction that recorded the transfer; the outbox
     * publisher sends it afterwards, and the auth service emails the beneficiary. The title
     * comes from the campaign's donations, which keep it, so marking a payout paid does not
     * depend on the campaign service answering.
     */
    private void announcePaid(Payout payout) {
        List<String> titles = jdbc.queryForList("SELECT campaign_title FROM donations WHERE campaign_id = ?"
                + " AND campaign_title IS NOT NULL ORDER BY id DESC LIMIT 1", String.class, payout.getCampaignId());
        Instant now = Instant.now();
        PayoutEvent event = new PayoutEvent(UUID.randomUUID().toString(), EventTopics.PAYOUT_PAID, now,
                payout.getId(), payout.getCampaignId(), payout.getAmountMinor(), payout.getCurrency(),
                payout.getBeneficiaryId(), titles.isEmpty() ? null : titles.get(0), payout.getTransactionReference());
        outbox.save(new OutboxEvent(event.eventId(), EventTopics.PAYOUT_PAID, json.writeValueAsString(event), now));
    }

    /** Refuses or withdraws a payout that has not been paid. Its amount becomes available again. */
    public Payout reject(CurrentUser admin, long payoutId, String reason) {
        return transaction.execute(status -> {
            Payout payout = locked(payoutId);
            if (payout.getStatus() != Payout.Status.PENDING && payout.getStatus() != Payout.Status.APPROVED) {
                throw new ConflictException("A payout that is already paid or rejected cannot be rejected");
            }
            payout.setStatus(Payout.Status.REJECTED);
            payout.setRejectedBy(admin.id());
            payout.setRejectedAt(Instant.now());
            payout.setRejectionReason(reason.trim());
            audit.record(admin, "PAYOUT_REJECTED", "PAYOUT", payoutId, "amountMinor=" + payout.getAmountMinor());
            return payout;
        });
    }

    public List<Payout> byBeneficiary(Long beneficiaryId) {
        return payouts.findByBeneficiaryIdOrderByIdDesc(beneficiaryId);
    }

    public List<Payout> all() {
        return payouts.findAllByOrderByIdDesc();
    }

    /** Where a campaign's money stands. Its beneficiary and administrators may ask. */
    public CampaignFunds funds(CurrentUser caller, long campaignId) {
        if (!caller.isAdmin()) {
            caller.requireSelfOrAdmin(campaigns.get(campaignId).beneficiaryId());
        }
        return fundsOf(campaignId);
    }

    private CampaignFunds fundsOf(long campaignId) {
        long[] donations = jdbc.queryForObject("SELECT COALESCE(SUM(amount_minor), 0), COALESCE(SUM(fee_minor), 0)"
                + " FROM donations WHERE campaign_id = ? AND status = 'CAPTURED'",
                (row, n) -> new long[] {row.getLong(1), row.getLong(2)}, campaignId);
        long[] paid = jdbc.queryForObject("SELECT COALESCE(SUM(CASE WHEN status = 'PROCESSED' THEN amount_minor END), 0),"
                + " COALESCE(SUM(CASE WHEN status IN ('PENDING', 'APPROVED') THEN amount_minor END), 0)"
                + " FROM payouts WHERE campaign_id = ?",
                (row, n) -> new long[] {row.getLong(1), row.getLong(2)}, campaignId);
        return new CampaignFunds(campaignId, Paise.CURRENCY, donations[0], donations[1], paid[0], paid[1],
                donations[0] - donations[1] - paid[0] - paid[1]);
    }

    /**
     * Runs the work in a transaction that holds the campaign's lock row. The row is created
     * first, on its own, so that the transaction only ever has to wait for a lock and never
     * for another transaction's unfinished insert.
     */
    private <T> T underCampaignLock(long campaignId, Supplier<T> work) {
        jdbc.update("INSERT IGNORE INTO campaign_fund_locks (campaign_id) VALUES (?)", campaignId);
        return transaction.execute(status -> {
            jdbc.queryForObject("SELECT campaign_id FROM campaign_fund_locks WHERE campaign_id = ? FOR UPDATE",
                    Long.class, campaignId);
            return work.get();
        });
    }

    private Long campaignOf(long payoutId) {
        List<Long> found = jdbc.query("SELECT campaign_id FROM payouts WHERE id = ?",
                (row, n) -> (Long) row.getObject(1, Long.class), payoutId);
        if (found.isEmpty()) {
            throw new ResourceNotFoundException("Payout not found");
        }
        return found.get(0);
    }

    private Payout locked(long payoutId) {
        return payouts.findByIdForUpdate(payoutId).orElseThrow(() -> new ResourceNotFoundException("Payout not found"));
    }

    private static String rupees(long minor) {
        return minor % 100 == 0 ? String.valueOf(minor / 100) : BigDecimal.valueOf(minor, 2).toPlainString();
    }
}
