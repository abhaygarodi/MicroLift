package com.microlift.donationservice.outbox;

import com.microlift.common.events.EventTopics;
import com.microlift.donationservice.entity.OutboxEvent;
import com.microlift.donationservice.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the events waiting in the outbox table to the message broker.
 *
 * <p>An event is marked as sent only after the broker has confirmed that it stored the
 * message in a queue. If the broker is down, or accepts a message but has nowhere to put
 * it, nothing is marked and the same rows are tried again on the next round. An event can
 * therefore be delivered more than once, never zero times; consumers apply each event ID
 * once.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;

    private final OutboxEventRepository outbox;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate transaction;
    private final int batchSize;
    private final AtomicBoolean unroutable = new AtomicBoolean();
    private volatile Instant lastFailureLogged = Instant.EPOCH;

    public OutboxPublisher(OutboxEventRepository outbox, RabbitTemplate rabbit, PlatformTransactionManager transactions,
            @Value("${microlift.outbox.batch-size:100}") int batchSize) {
        this.outbox = outbox;
        this.rabbit = rabbit;
        this.transaction = new TransactionTemplate(transactions);
        this.batchSize = batchSize;
        // "Mandatory" makes the broker hand back a message no queue would take.
        this.rabbit.setMandatory(true);
        this.rabbit.setReturnsCallback(returned -> unroutable.set(true));
    }

    @Scheduled(fixedDelayString = "${microlift.outbox.poll-interval-ms:1000}")
    public void publishPending() {
        try {
            int sent;
            do {
                sent = transaction.execute(status -> publishBatch());
            } while (sent == batchSize);
        } catch (RuntimeException e) {
            // Expected while the broker is unreachable; say so once a minute, not once a second.
            if (lastFailureLogged.plusSeconds(60).isBefore(Instant.now())) {
                lastFailureLogged = Instant.now();
                log.warn("Outbox events could not be published and will be retried: {}", e.getMessage());
            }
        }
    }

    private int publishBatch() {
        List<OutboxEvent> batch = outbox.lockNextUnpublished(batchSize);
        if (batch.isEmpty()) {
            return 0;
        }
        unroutable.set(false);
        rabbit.invoke(channel -> {
            for (OutboxEvent event : batch) {
                channel.convertAndSend(EventTopics.EXCHANGE, event.getRoutingKey(), event.getPayload(), message -> {
                    message.getMessageProperties().setMessageId(event.getEventId());
                    message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    return message;
                });
            }
            channel.waitForConfirmsOrDie(CONFIRM_TIMEOUT_MILLIS);
            return null;
        });
        if (unroutable.get()) {
            throw new IllegalStateException("The broker has no queue for these events yet");
        }
        Instant now = Instant.now();
        batch.forEach(event -> event.setPublishedAt(now));
        return batch.size();
    }
}
