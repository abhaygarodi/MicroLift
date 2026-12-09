package com.microlift.notifications;

import com.microlift.common.events.PayoutEvent;
import com.microlift.config.MessagingConfig;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Receives paid payouts from the broker. A message is acknowledged only after it has been
 * handled; one that keeps failing is moved to the dead-letter queue after a few tries.
 */
@Component
public class PayoutEventsListener {

    private final PayoutMailService mails;
    private final ObjectMapper json;

    public PayoutEventsListener(PayoutMailService mails, ObjectMapper json) {
        this.mails = mails;
        this.json = json;
    }

    @RabbitListener(queues = MessagingConfig.PAYOUT_MAIL_QUEUE)
    public void onPayoutPaid(String payload) {
        mails.onPaid(json.readValue(payload, PayoutEvent.class));
    }
}
