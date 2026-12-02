package com.microlift.campaignservice.funds;

import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import java.sql.Timestamp;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the raised total of a campaign in step with donations.
 *
 * <p>The donation service is the record of what was paid; the total here is derived from
 * the events it publishes. Events can arrive twice and in any order, so each one is first
 * written to {@code campaign_contributions} under its own ID. Only if that row is new does
 * the total change, and it changes with a single {@code UPDATE ... SET x = x + ?}, which the
 * database applies one at a time however many arrive together. Nothing is read first, so
 * nothing can be overwritten.
 */
@Service
public class ContributionService {

    private static final Logger log = LoggerFactory.getLogger(ContributionService.class);

    private static final String RECORD = """
            INSERT IGNORE INTO campaign_contributions (event_id, donation_id, kind, campaign_id, amount_minor, applied_at)
            VALUES (?, ?, ?, ?, ?, ?)""";

    /**
     * MySQL assigns left to right, so the status test sees the new total. A campaign that
     * reaches its goal completes; one that drops back below it through a refund reopens.
     */
    private static final String APPLY = """
            UPDATE campaigns
            SET raised_amount_minor = GREATEST(raised_amount_minor + ?, 0),
                status = CASE
                    WHEN status = 'ACTIVE' AND goal_amount_minor IS NOT NULL AND raised_amount_minor >= goal_amount_minor
                        THEN 'COMPLETED'
                    WHEN status = 'COMPLETED' AND goal_amount_minor IS NOT NULL AND raised_amount_minor < goal_amount_minor
                        THEN 'ACTIVE'
                    ELSE status END,
                version = version + 1
            WHERE id = ?""";

    private final JdbcTemplate jdbc;

    public ContributionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Applies one donation event to its campaign.
     *
     * @return {@code true} if the total changed, {@code false} if this event was applied before
     */
    @Transactional
    public boolean apply(DonationEvent event) {
        boolean refund = EventTopics.DONATION_REFUNDED.equals(event.type());
        if (!refund && !EventTopics.DONATION_CAPTURED.equals(event.type())) {
            throw new IllegalArgumentException("Not a donation event this service applies: " + event.type());
        }
        if (event.eventId() == null || event.donationId() == null || event.campaignId() == null
                || event.amountMinor() <= 0) {
            throw new IllegalArgumentException("Incomplete donation event " + event.eventId());
        }
        int recorded = jdbc.update(RECORD, event.eventId(), event.donationId(), refund ? "REFUNDED" : "CAPTURED",
                event.campaignId(), event.amountMinor(), Timestamp.from(Instant.now()));
        if (recorded == 0) {
            log.info("Donation event {} for donation {} was already applied", event.eventId(), event.donationId());
            return false;
        }
        long change = refund ? -event.amountMinor() : event.amountMinor();
        int campaigns = jdbc.update(APPLY, change, event.campaignId());
        if (campaigns == 0) {
            // The money was still paid and stays in the donation ledger; only this projection has no home.
            log.warn("Donation {} is for campaign {}, which no longer exists", event.donationId(), event.campaignId());
        }
        return true;
    }
}
