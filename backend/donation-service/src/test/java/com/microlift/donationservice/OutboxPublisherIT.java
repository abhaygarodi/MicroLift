package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.EventTopics;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The outbox publisher with an event the broker has no queue for. */
class OutboxPublisherIT extends IntegrationTestBase {

    @Test
    void anEventWithNoQueueWaitsWithoutHoldingBackOrRepeatingTheOthers() {
        // A kind of event whose consumer has not declared its queue yet.
        String waiting = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO outbox_events (event_id, routing_key, payload, created_at) VALUES (?, ?, ?, UTC_TIMESTAMP(6))",
                waiting, "test.nobody-listens", "{}");
        try {
            Map<String, Object> donation = donate(newId(), newId(), 10_000);
            Object donationId = donation.get("id");

            // The donation behind it is published and marked, once.
            assertThat(publishedFor(donationId, 1)).singleElement()
                    .satisfies(event -> assertThat(event.type()).isEqualTo(EventTopics.DONATION_CAPTURED));
            await(() -> jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE payload LIKE ? AND published_at IS NULL",
                    Integer.class, "%\"donationId\":" + donationId + ",%") == 0, Duration.ofSeconds(20));
            // Several more rounds of the publisher: still one copy.
            pause(Duration.ofSeconds(3));
            assertThat(publishedFor(donationId, 1)).hasSize(1);

            // The event with no queue is still waiting to be sent.
            assertThat(jdbc.queryForObject("SELECT published_at IS NULL FROM outbox_events WHERE event_id = ?",
                    Boolean.class, waiting)).isTrue();
        } finally {
            jdbc.update("DELETE FROM outbox_events WHERE event_id = ?", waiting);
        }
    }
}
