package com.microlift.donationservice.outbox;

import com.microlift.common.events.EventTopics;
import com.microlift.donationservice.entity.OutboxEvent;
import com.microlift.donationservice.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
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
 * message in a queue. If the broker is down, nothing is marked and the same rows are tried
 * again on the next round. If the broker accepts a message but has no queue for it (its
 * consumer has not declared one yet, for example while a new kind of event is being rolled
 * out), only that event waits; the others in the batch are marked as usual. (Should a whole
 * batch have no queue, later events wait behind it; the EventsNotDelivered alert fires either
 * way.) An event can therefore be delivered more than once, never zero times; consumers apply
 * each event ID once.
 *
 * <p>Each message carries its own {@link CorrelationData}: the broker's answer for that
 * message, and whether it handed the message back, arrive there. Spring AMQP sets the returned
 * message before it completes the confirmation, so the two are read together reliably.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final long CONFIRM_TIMEOUT_MILLIS = 5_000;

    private final OutboxEventRepository outbox;
    private final RabbitTemplate rabbit;
    private final TransactionTemplate transaction;
    private final int batchSize;
    private volatile Instant lastFailureLogged = Instant.EPOCH;
    private volatile Instant lastUnroutableLogged = Instant.EPOCH;

    public OutboxPublisher(OutboxEventRepository outbox, RabbitTemplate rabbit, PlatformTransactionManager transactions,
            @Value("${microlift.outbox.batch-size:100}") int batchSize) {
        this.outbox = outbox;
        this.rabbit = rabbit;
        this.transaction = new TransactionTemplate(transactions);
        this.batchSize = batchSize;
        // "Mandatory" makes the broker hand back a message no queue would take.
        this.rabbit.setMandatory(true);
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

    /** Sends one batch and marks what the broker stored; returns how many rows were marked. */
    private int publishBatch() {
        List<OutboxEvent> batch = outbox.lockNextUnpublished(batchSize);
        if (batch.isEmpty()) {
            return 0;
        }
        List<CorrelationData> answers = new ArrayList<>(batch.size());
        // One channel for the whole batch, so the events leave in the order they were written.
        rabbit.invoke(operations -> {
            for (OutboxEvent event : batch) {
                CorrelationData answer = new CorrelationData(event.getEventId());
                operations.convertAndSend(EventTopics.EXCHANGE, event.getRoutingKey(), event.getPayload(), message -> {
                    message.getMessageProperties().setMessageId(event.getEventId());
                    message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                    return message;
                }, answer);
                answers.add(answer);
            }
            return null;
        });

        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CONFIRM_TIMEOUT_MILLIS);
        Instant now = Instant.now();
        Set<String> waiting = new TreeSet<>();
        int marked = 0;
        for (int i = 0; i < batch.size(); i++) {
            OutboxEvent event = batch.get(i);
            CorrelationData answer = answers.get(i);
            if (stored(answer, deadline)) {
                event.setPublishedAt(now);
                marked++;
            } else if (answer.getReturned() != null) {
                waiting.add(event.getRoutingKey());
            }
        }
        if (!waiting.isEmpty() && lastUnroutableLogged.plusSeconds(60).isBefore(now)) {
            lastUnroutableLogged = now;
            log.warn("The broker has no queue for {} events yet; they wait in the outbox and are retried", waiting);
        }
        return marked;
    }

    /** Whether the broker confirmed this message and did not hand it back. */
    private static boolean stored(CorrelationData answer, long deadline) {
        try {
            CorrelationData.Confirm confirm = answer.getFuture().get(Math.max(0, deadline - System.nanoTime()),
                    TimeUnit.NANOSECONDS);
            return confirm.ack() && answer.getReturned() == null;
        } catch (TimeoutException e) {
            // Nothing in this batch is marked; all of it is tried again.
            throw new IllegalStateException("The broker did not confirm the events within "
                    + CONFIRM_TIMEOUT_MILLIS + " ms", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The broker's confirmation failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the broker", e);
        }
    }
}
