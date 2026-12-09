package com.microlift.notifications;

import com.microlift.common.events.PayoutEvent;
import com.microlift.mail.PayoutMail;
import com.microlift.repository.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a paid payout into an email to the beneficiary. As with donations, each event is
 * recorded under its ID first, in the transaction that queues the email, so a repeat sends
 * nothing.
 */
@Service
public class PayoutMailService {

    private static final String PAID = "PAYOUT_PAID";

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    public PayoutMailService(UserRepository users, JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.users = users;
        this.jdbc = jdbc;
        this.events = events;
    }

    @Transactional
    public void onPaid(PayoutEvent event) {
        if (event.eventId() == null || event.payoutId() == null) {
            throw new IllegalArgumentException("A payout event needs an ID and a payout");
        }
        int firstTime = jdbc.update("INSERT IGNORE INTO sent_notifications (event_id, kind, sent_at) VALUES (?, ?, NOW(6))",
                event.eventId(), PAID);
        if (firstTime == 0 || event.beneficiaryId() == null) {
            return;
        }
        // The account may have been deleted since: then there is nobody to write to.
        users.findById(event.beneficiaryId()).ifPresent(beneficiary -> events.publishEvent(new PayoutMail(
                beneficiary.getEmail(), beneficiary.getFullName(), event.amountMinor(), event.currency(),
                event.campaignTitle(), event.payoutId(), event.bankReference())));
    }
}
