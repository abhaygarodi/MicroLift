package com.microlift.campaignservice.config;

import com.microlift.common.events.EventTopics;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * This service's corner of the broker: one queue for the donation events it applies, and
 * one dead-letter queue for the messages it could not apply. Declaring them here means a
 * fresh broker is set up by the service that uses them.
 */
@Configuration
public class MessagingConfig {

    public static final String DONATION_EVENTS_QUEUE = "campaign.donation-events";
    public static final String DONATION_EVENTS_DEAD_LETTERS = "campaign.donation-events.dlq";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EventTopics.EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(EventTopics.DEAD_LETTER_EXCHANGE, true, false);
    }

    /** A quorum queue keeps its messages on disk and, in a cluster, on several nodes. */
    @Bean
    public Queue donationEventsQueue() {
        return QueueBuilder.durable(DONATION_EVENTS_QUEUE)
                .quorum()
                .deadLetterExchange(EventTopics.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DONATION_EVENTS_DEAD_LETTERS)
                .build();
    }

    @Bean
    public Queue donationEventsDeadLetters() {
        return QueueBuilder.durable(DONATION_EVENTS_DEAD_LETTERS).quorum().build();
    }

    @Bean
    public Binding capturedDonations(Queue donationEventsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(donationEventsQueue).to(eventsExchange).with(EventTopics.DONATION_CAPTURED);
    }

    @Bean
    public Binding refundedDonations(Queue donationEventsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(donationEventsQueue).to(eventsExchange).with(EventTopics.DONATION_REFUNDED);
    }

    @Bean
    public Binding deadLetters(Queue donationEventsDeadLetters, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(donationEventsDeadLetters).to(deadLetterExchange).with(DONATION_EVENTS_DEAD_LETTERS);
    }
}
