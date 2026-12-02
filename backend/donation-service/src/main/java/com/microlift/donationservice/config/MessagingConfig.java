package com.microlift.donationservice.config;

import com.microlift.common.events.EventTopics;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * This service publishes donation events to the shared topic exchange and consumes nothing.
 * Declaring the exchange here means it exists on a fresh broker whichever service starts
 * first; the queues belong to the services that read from them.
 */
@Configuration
public class MessagingConfig {

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EventTopics.EXCHANGE, true, false);
    }
}
