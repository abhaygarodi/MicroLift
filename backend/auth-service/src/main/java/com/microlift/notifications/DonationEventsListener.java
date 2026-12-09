package com.microlift.notifications;

import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import com.microlift.config.MessagingConfig;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives captured and refunded donations from the broker. Both arrive on one queue, told
 * apart by the routing key. A message is acknowledged only after it has been handled; one that
 * keeps failing is moved to the dead-letter queue after a few tries, and so is one with a
 * routing key this service has no email for.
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
    public void onDonationEvent(String payload, @Header(AmqpHeaders.RECEIVED_ROUTING_KEY) String routingKey) {
        switch (routingKey) {
            case EventTopics.DONATION_CAPTURED -> mails.onCaptured(json.readValue(payload, DonationEvent.class));
            case EventTopics.DONATION_REFUNDED -> mails.onRefunded(json.readValue(payload, DonationEvent.class));
            default -> throw new AmqpRejectAndDontRequeueException("No email for events of type " + routingKey);
        }
    }
}
