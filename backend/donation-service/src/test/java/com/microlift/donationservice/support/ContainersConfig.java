package com.microlift.donationservice.support;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * Real MySQL 8.4 and RabbitMQ for integration tests, plus queues that play the part of the
 * consumers (of donation events and of payout events) so the tests can read what the service
 * published.
 */
@TestConfiguration(proxyBeanMethods = false)
public class ContainersConfig {

    public static final String OBSERVER_QUEUE = "test.donation-events";
    public static final String PAYOUT_OBSERVER_QUEUE = "test.payout-events";

    @Bean
    @ServiceConnection
    MySQLContainer mysql() {
        return new MySQLContainer("mysql:8.4");
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbit() {
        return new RabbitMQContainer("rabbitmq:4-alpine");
    }

    @Bean
    Queue observerQueue() {
        return QueueBuilder.durable(OBSERVER_QUEUE).build();
    }

    @Bean
    Binding observerBinding(Queue observerQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(observerQueue).to(eventsExchange).with("donation.*");
    }

    @Bean
    Queue payoutObserverQueue() {
        return QueueBuilder.durable(PAYOUT_OBSERVER_QUEUE).build();
    }

    @Bean
    Binding payoutObserverBinding(Queue payoutObserverQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(payoutObserverQueue).to(eventsExchange).with("payout.*");
    }
}
