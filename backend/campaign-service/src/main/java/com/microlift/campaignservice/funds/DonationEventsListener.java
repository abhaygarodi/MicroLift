package com.microlift.campaignservice.funds;

import com.microlift.campaignservice.config.MessagingConfig;
import com.microlift.common.events.DonationEvent;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives donation events from the broker. A message that cannot be applied is retried a
 * few times and then moved to the dead-letter queue, where it waits for a person; it is
 * never dropped and never blocks the messages behind it.
 */
@Component
public class DonationEventsListener {

    private final ContributionService contributions;
    private final ObjectMapper json;

    public DonationEventsListener(ContributionService contributions, ObjectMapper json) {
        this.contributions = contributions;
        this.json = json;
    }

    @RabbitListener(queues = MessagingConfig.DONATION_EVENTS_QUEUE)
    public void onDonationEvent(String payload) {
        contributions.apply(json.readValue(payload, DonationEvent.class));
    }
}
