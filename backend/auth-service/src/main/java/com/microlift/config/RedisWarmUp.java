package com.microlift.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Opens the connection to Redis while the service starts, before it reports ready.
 *
 * <p>The connection is otherwise opened by the first request that needs it. Opening it is
 * the slow part (more so just after start), and a request that runs out of time doing so
 * is let through without its failed-login count or token check. Here it costs nothing.
 * If Redis does not answer, the service starts anyway: Redis is not needed to sign in, and
 * the connection is opened again when it is first used.
 */
@Component
public class RedisWarmUp implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RedisWarmUp.class);

    private final RedisConnectionFactory connections;

    public RedisWarmUp(RedisConnectionFactory connections) {
        this.connections = connections;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (RedisConnection connection = connections.getConnection()) {
            connection.ping();
        } catch (RuntimeException e) {
            log.warn("Redis did not answer at start; the connection is opened again when it is first needed: {}",
                    e.getMessage());
        }
    }
}
