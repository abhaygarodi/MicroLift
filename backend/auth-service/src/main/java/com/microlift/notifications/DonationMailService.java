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
 * Turns a captured donation into two emails: a receipt for the donor and a notice for the
 * beneficiary. This service does it because it is the one that knows names and addresses;
 * the event itself carries only identifiers.
 *
 * <p>An event can arrive more than once. Each is recorded under its ID first, in the same
 * transaction that queues the emails, so a repeat sends nothing.
 */
@Service
public class DonationMailService {

    private static final String KIND = "DONATION_CAPTURED";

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
        if (event.eventId() == null || event.donationId() == null) {
            throw new IllegalArgumentException("A donation event needs an ID and a donation");
        }
        int firstTime = jdbc.update("INSERT IGNORE INTO sent_notifications (event_id, kind, sent_at) VALUES (?, ?, NOW(6))",
                event.eventId(), KIND);
        if (firstTime == 0) {
            return;
        }
        User donor = event.donorId() == null ? null : users.findById(event.donorId()).orElse(null);
        User beneficiary = event.beneficiaryId() == null ? null : users.findById(event.beneficiaryId()).orElse(null);
        // An account may have been deleted since, and older events name nobody: then there is nobody to write to.
        if (donor != null) {
            events.publishEvent(new DonationMail(DonationMail.Kind.DONATION_RECEIPT, donor.getEmail(), donor.getFullName(),
                    event.amountMinor(), event.currency(), event.campaignTitle(), event.donationId(), null));
        }
        if (beneficiary != null) {
            boolean named = donor != null && !Boolean.TRUE.equals(event.anonymous());
            events.publishEvent(new DonationMail(DonationMail.Kind.DONATION_RECEIVED, beneficiary.getEmail(),
                    beneficiary.getFullName(), event.amountMinor(), event.currency(), event.campaignTitle(),
                    event.donationId(), named ? donor.getFullName() : null));
        }
    }
}
