package com.microlift.notifications;

import com.microlift.common.events.DonationEvent;
import com.microlift.entity.User;
import com.microlift.mail.DonationMail;
import com.microlift.repository.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns donation events into emails. A captured donation gives a receipt for the donor and a
 * notice for the beneficiary; a refunded one, a confirmation for the donor and a notice for
 * the beneficiary. This service does it because it is the one that knows names and
 * addresses; the event itself carries only identifiers.
 *
 * <p>An event can arrive more than once. Each is recorded under its ID first, in the same
 * transaction that queues the emails, so a repeat sends nothing.
 */
@Service
public class DonationMailService {

    private static final String CAPTURED = "DONATION_CAPTURED";
    private static final String REFUNDED = "DONATION_REFUNDED";

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    public DonationMailService(UserRepository users, JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.users = users;
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional
    public void onCaptured(DonationEvent event) {
        if (!firstTime(event, CAPTURED)) {
            return;
        }
        User donor = person(event.donorId());
        User beneficiary = person(event.beneficiaryId());
        // An account may have been deleted since, and older events name nobody: then there is nobody to write to.
        if (donor != null) {
            send(DonationMail.Kind.DONATION_RECEIPT, donor, event, null);
        }
        if (beneficiary != null) {
            boolean named = donor != null && !Boolean.TRUE.equals(event.anonymous());
            send(DonationMail.Kind.DONATION_RECEIVED, beneficiary, event, named ? donor.getFullName() : null);
        }
    }

    @Transactional
    public void onRefunded(DonationEvent event) {
        if (!firstTime(event, REFUNDED)) {
            return;
        }
        User donor = person(event.donorId());
        User beneficiary = person(event.beneficiaryId());
        if (donor != null) {
            send(DonationMail.Kind.REFUND_CONFIRMATION, donor, event, null);
        }
        // The beneficiary is not told who asked for their money back.
        if (beneficiary != null) {
            send(DonationMail.Kind.REFUND_NOTICE, beneficiary, event, null);
        }
    }

    /** Records the event as handled; false if it already was. */
    private boolean firstTime(DonationEvent event, String kind) {
        if (event.eventId() == null || event.donationId() == null) {
            throw new IllegalArgumentException("A donation event needs an ID and a donation");
        }
        return jdbc.update("INSERT IGNORE INTO sent_notifications (event_id, kind, sent_at) VALUES (?, ?, NOW(6))",
                event.eventId(), kind) == 1;
    }

    private User person(Long userId) {
        return userId == null ? null : users.findById(userId).orElse(null);
    }

    private void send(DonationMail.Kind kind, User to, DonationEvent event, String donorName) {
        events.publishEvent(new DonationMail(kind, to.getEmail(), to.getFullName(), event.amountMinor(),
                event.currency(), event.campaignTitle(), event.donationId(), donorName));
    }
}
