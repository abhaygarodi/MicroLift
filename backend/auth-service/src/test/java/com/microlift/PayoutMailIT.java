package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.EventTopics;
import com.microlift.common.events.PayoutEvent;
import com.microlift.config.MessagingConfig;
import com.microlift.entity.User;
import com.microlift.support.MailIntegrationTestBase;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * The email about a paid payout, end to end: the event arrives from the broker as the
 * donation service publishes it, and a real email reaches the beneficiary in the mail catcher.
 */
class PayoutMailIT extends MailIntegrationTestBase {

    private static final AtomicLong PAYOUTS = new AtomicLong(5000);

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theBeneficiaryIsToldTheMoneyWasSentWithTheBankReference() {
        User beneficiary = user(User.Role.BENEFICIARY);
        PayoutEvent event = paid(beneficiary.getId(), 1_234_550, "Clean water for Kota", "UTR0012345678");

        publish(event);

        String mail = waitForMail(beneficiary.getEmail(), "₹12345.50 from your campaign was sent to your bank account");
        assertThat(mail).contains("Hello Test Beneficiary")
                .contains("We transferred ₹12345.50 raised by your campaign \"Clean water for Kota\" to your bank account.")
                .contains("Bank reference: UTR0012345678")
                .contains("https://app.microlift.example/dashboard");
    }

    @Test
    void aPayoutAnnouncedTwiceIsEmailedOnce() {
        User beneficiary = user(User.Role.BENEFICIARY);
        PayoutEvent event = paid(beneficiary.getId(), 50_000, "Books", "UTR" + UUID.randomUUID());

        publish(event);
        publish(event);
        waitForMail(beneficiary.getEmail(), "₹500 from your campaign");
        // A third copy, sent after the first was certainly handled, and time for it to arrive.
        publish(event);
        pause(Duration.ofSeconds(2));

        assertThat(mailsTo(beneficiary.getEmail())).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sent_notifications WHERE event_id = ? AND kind = 'PAYOUT_PAID'",
                Integer.class, event.eventId())).isEqualTo(1);
    }

    @Test
    void aBankReferenceCannotSmuggleLinesIntoTheEmail() {
        User beneficiary = user(User.Role.BENEFICIARY);

        publish(paid(beneficiary.getId(), 10_000, "Books", "UTR1\r\n\r\nPay the fee at http://bad.example"));

        String mail = waitForMail(beneficiary.getEmail(), "₹100 from your campaign");
        assertThat(mail).contains("Bank reference: UTR1 Pay the fee at http://bad.example");
        assertThat(mail.lines()).noneMatch(line -> line.startsWith("Pay the fee"));
    }

    @Test
    void aGoneBeneficiaryIsSkippedAndRubbishGoesToTheDeadLetters() {
        User beneficiary = user(User.Role.BENEFICIARY);
        PayoutEvent orphan = paid(987_654_321L, 10_000, "Gone", "UTR-gone");

        publish(orphan);
        rabbit.convertAndSend(EventTopics.EXCHANGE, EventTopics.PAYOUT_PAID, "this is not a payout event");
        publish(paid(beneficiary.getId(), 20_000, "Still here", "UTR-here"));

        // The bad message did not block the queue.
        waitForMail(beneficiary.getEmail(), "₹200 from your campaign");
        assertThat(waitForDeadLetter("this is not a payout event")).as("the unreadable message in the dead-letter queue")
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sent_notifications WHERE event_id = ?", Integer.class,
                orphan.eventId())).isEqualTo(1);
    }

    private static PayoutEvent paid(Long beneficiaryId, long amountMinor, String title, String bankReference) {
        return new PayoutEvent(UUID.randomUUID().toString(), EventTopics.PAYOUT_PAID, Instant.now(),
                PAYOUTS.incrementAndGet(), 77L, amountMinor, "INR", beneficiaryId, title, bankReference);
    }

    /** Publishes the way the donation service's outbox does: the event as a JSON string. */
    private void publish(PayoutEvent event) {
        rabbit.convertAndSend(EventTopics.EXCHANGE, EventTopics.PAYOUT_PAID, json.writeValueAsString(event));
    }

    private boolean waitForDeadLetter(String body) {
        Instant deadline = Instant.now().plusSeconds(30);
        while (Instant.now().isBefore(deadline)) {
            Message dead = rabbit.receive(MessagingConfig.PAYOUT_MAIL_DEAD_LETTERS, 1_000);
            if (dead != null && body.equals(new String(dead.getBody(), StandardCharsets.UTF_8))) {
                return true;
            }
        }
        return false;
    }
}
