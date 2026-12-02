package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import com.microlift.config.MessagingConfig;
import com.microlift.entity.User;
import com.microlift.support.MailIntegrationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * The emails about a captured donation, end to end: an event arrives from the broker as
 * the donation service publishes it, and real emails reach the mail catcher.
 */
class DonationMailIT extends MailIntegrationTestBase {

    private static final AtomicLong DONATIONS = new AtomicLong(9000);

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theDonorGetsAReceiptAndTheBeneficiaryIsToldWhoGave() {
        User donor = user(User.Role.DONOR);
        User beneficiary = user(User.Role.BENEFICIARY);
        DonationEvent event = captured(donor, beneficiary, 50_000, "School fees for Asha", false);

        publish(event);

        String receipt = waitForMail(donor.getEmail(), "Thank you for your donation to School fees for Asha");
        assertThat(receipt).contains("Hello Test Donor").contains("your donation of ₹500 to \"School fees for Asha\"")
                .contains("Donation reference: #" + event.donationId())
                .contains("https://app.microlift.example/dashboard");
        String notice = waitForMail(beneficiary.getEmail(), "Your campaign received a donation of ₹500");
        assertThat(notice).contains("Hello Test Beneficiary").contains("\"School fees for Asha\"")
                .contains("from Test Donor.");
        // Neither email carries the other person's address.
        assertThat(receipt).doesNotContain(beneficiary.getEmail());
        assertThat(notice).doesNotContain(donor.getEmail());
    }

    @Test
    void anAnonymousDonorIsNotNamedToTheBeneficiary() {
        User donor = user(User.Role.DONOR);
        User beneficiary = user(User.Role.BENEFICIARY);

        publish(captured(donor, beneficiary, 49_950, "Surgery for Ravi", true));

        String notice = waitForMail(beneficiary.getEmail(), "Your campaign received a donation of ₹499.50");
        assertThat(notice).contains("a donor who chose to stay anonymous").doesNotContain(donor.getFullName())
                .doesNotContain(donor.getEmail());
        // The donor still gets their own receipt.
        assertThat(waitForMail(donor.getEmail(), "Thank you for your donation")).contains("₹499.50");
    }

    @Test
    void anEventDeliveredTwiceSendsEachEmailOnce() {
        User donor = user(User.Role.DONOR);
        User beneficiary = user(User.Role.BENEFICIARY);
        DonationEvent event = captured(donor, beneficiary, 10_000, "Books", false);

        publish(event);
        publish(event);
        waitForMail(donor.getEmail(), "Thank you for your donation");
        waitForMail(beneficiary.getEmail(), "Your campaign received");
        // A third copy, sent after the first was certainly handled, and time for it to arrive.
        publish(event);
        pause(Duration.ofSeconds(2));

        assertThat(mailsTo(donor.getEmail())).hasSize(1);
        assertThat(mailsTo(beneficiary.getEmail())).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sent_notifications WHERE event_id = ?", Integer.class,
                event.eventId())).isEqualTo(1);
    }

    @Test
    void aCampaignTitleCannotSmuggleLinesIntoTheEmail() {
        User donor = user(User.Role.DONOR);
        User beneficiary = user(User.Role.BENEFICIARY);

        publish(captured(donor, beneficiary, 10_000, "Help\r\nBcc: attacker@example.com\r\n\r\nClick here", false));

        waitForMail(donor.getEmail(), "Thank you for your donation to Help Bcc: attacker@example.com Click here");
        Map<String, Object> summary = mailsTo(donor.getEmail()).get(0);
        assertThat(String.valueOf(summary.get("Bcc"))).doesNotContain("attacker");
        assertThat(mailsTo("attacker@example.com")).isEmpty();
    }

    @Test
    void anEventThatNamesNobodyOrSomeoneWhoIsGoneIsHandledQuietlyAndRubbishGoesToTheDeadLetters() {
        User donor = user(User.Role.DONOR);
        // An older event: only the money, nobody named.
        DonationEvent old = new DonationEvent(UUID.randomUUID().toString(), EventTopics.DONATION_CAPTURED, Instant.now(),
                DONATIONS.incrementAndGet(), 77L, 5_000, "INR");
        // The beneficiary's account was deleted in the meantime.
        DonationEvent orphan = new DonationEvent(UUID.randomUUID().toString(), EventTopics.DONATION_CAPTURED, Instant.now(),
                DONATIONS.incrementAndGet(), 77L, 5_000, "INR", donor.getId(), 987_654_321L, "Gone", false);

        publish(old);
        rabbit.convertAndSend(EventTopics.EXCHANGE, EventTopics.DONATION_CAPTURED, "this is not a donation event");
        publish(orphan);

        // The donor of the second event still gets a receipt: the bad message did not block the queue.
        waitForMail(donor.getEmail(), "Thank you for your donation to Gone");
        Message dead = rabbit.receive(MessagingConfig.DONATION_MAIL_DEAD_LETTERS, 30_000);
        assertThat(dead).as("the unreadable message in the dead-letter queue").isNotNull();
        assertThat(new String(dead.getBody())).isEqualTo("this is not a donation event");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sent_notifications WHERE event_id IN (?, ?)", Integer.class,
                old.eventId(), orphan.eventId())).isEqualTo(2);
    }

    private static DonationEvent captured(User donor, User beneficiary, long amountMinor, String title, boolean anonymous) {
        return new DonationEvent(UUID.randomUUID().toString(), EventTopics.DONATION_CAPTURED, Instant.now(),
                DONATIONS.incrementAndGet(), 77L, amountMinor, "INR", donor.getId(), beneficiary.getId(), title, anonymous);
    }

    /** Publishes the way the donation service's outbox does: the event as a JSON string. */
    private void publish(DonationEvent event) {
        rabbit.convertAndSend(EventTopics.EXCHANGE, EventTopics.DONATION_CAPTURED, json.writeValueAsString(event));
    }
}
