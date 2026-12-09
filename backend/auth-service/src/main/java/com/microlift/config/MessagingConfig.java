package com.microlift.config;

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
 * This service's corner of the broker: a queue of donation events (captured and refunded)
 * and a queue of paid payouts, for which it sends the emails, each with a dead-letter queue
 * for events it could not handle.
 */
@Configuration
public class MessagingConfig {

    public static final String DONATION_MAIL_QUEUE = "auth.donation-mail";
    public static final String DONATION_MAIL_DEAD_LETTERS = "auth.donation-mail.dlq";
    public static final String PAYOUT_MAIL_QUEUE = "auth.payout-mail";
    public static final String PAYOUT_MAIL_DEAD_LETTERS = "auth.payout-mail.dlq";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EventTopics.EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(EventTopics.DEAD_LETTER_EXCHANGE, true, false);
    }

    @Bean
    public Queue donationMailQueue() {
        return QueueBuilder.durable(DONATION_MAIL_QUEUE)
                .quorum()
                .deadLetterExchange(EventTopics.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DONATION_MAIL_DEAD_LETTERS)
                .build();
    }

    @Bean
    public Queue donationMailDeadLetters() {
        return QueueBuilder.durable(DONATION_MAIL_DEAD_LETTERS).quorum().build();
    }

    @Bean
    public Binding capturedDonations(Queue donationMailQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(donationMailQueue).to(eventsExchange).with(EventTopics.DONATION_CAPTURED);
    }

    @Bean
    public Binding refundedDonations(Queue donationMailQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(donationMailQueue).to(eventsExchange).with(EventTopics.DONATION_REFUNDED);
    }

    @Bean
    public Binding deadLetters(Queue donationMailDeadLetters, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(donationMailDeadLetters).to(deadLetterExchange).with(DONATION_MAIL_DEAD_LETTERS);
    }

    @Bean
    public Queue payoutMailQueue() {
        return QueueBuilder.durable(PAYOUT_MAIL_QUEUE)
                .quorum()
                .deadLetterExchange(EventTopics.DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(PAYOUT_MAIL_DEAD_LETTERS)
                .build();
    }

    @Bean
    public Queue payoutMailDeadLetters() {
        return QueueBuilder.durable(PAYOUT_MAIL_DEAD_LETTERS).quorum().build();
    }

    @Bean
    public Binding paidPayouts(Queue payoutMailQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(payoutMailQueue).to(eventsExchange).with(EventTopics.PAYOUT_PAID);
    }

    @Bean
    public Binding payoutDeadLetters(Queue payoutMailDeadLetters, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(payoutMailDeadLetters).to(deadLetterExchange).with(PAYOUT_MAIL_DEAD_LETTERS);
    }
}
