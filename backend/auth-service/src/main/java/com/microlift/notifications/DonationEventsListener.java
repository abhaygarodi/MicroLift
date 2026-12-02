package com.microlift.notifications;

import com.microlift.common.events.DonationEvent;
import com.microlift.config.MessagingConfig;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives captured donations from the broker. A message is acknowledged only after it has
 * been handled; one that keeps failing is moved to the dead-letter queue after a few tries.
 */
@Component
public class DonationEventsListener {

    private final DonationMailService mails;
    private final ObjectMapper json;

    public DonationEventsListener(DonationMailService mails, ObjectMapper json) {
        this.mails = mails;
        this.json = json;
    }

    @RabbitListener(queues = MessagingConfig.DONATION_MAIL_QUEUE)
    public void onDonationCaptured(String payload) {
        mails.onCaptured(json.readValue(payload, DonationEvent.class));
    }
}
