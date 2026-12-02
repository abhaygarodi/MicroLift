package com.microlift.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

/**
 * Real MySQL 8.4, Redis, RabbitMQ and a mail catcher for integration tests, started with the test
 * application and wired in.
 */
@TestConfiguration(proxyBeanMethods = false)
public class MySqlContainerConfig {

    public static final int MAILPIT_SMTP = 1025;
    public static final int MAILPIT_HTTP = 8025;

    @Bean
    @ServiceConnection
    MySQLContainer mysql() {
        return new MySQLContainer("mysql:8.4");
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redis() {
        return new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    }

    @Bean
    @ServiceConnection
    RabbitMQContainer rabbit() {
        return new RabbitMQContainer("rabbitmq:4-alpine");
    }

    /** Mailpit accepts every email over SMTP and lets a test read it back over HTTP. */
    @Bean
    GenericContainer<?> mailpit() {
        return new GenericContainer<>("axllent/mailpit:latest").withExposedPorts(MAILPIT_SMTP, MAILPIT_HTTP);
    }

    @Bean
    DynamicPropertyRegistrar mailProperties(GenericContainer<?> mailpit) {
        return registry -> {
            registry.add("spring.mail.host", mailpit::getHost);
            registry.add("spring.mail.port", () -> mailpit.getMappedPort(MAILPIT_SMTP));
            registry.add("microlift.web.base-url", () -> "https://app.microlift.example");
        };
    }
}
