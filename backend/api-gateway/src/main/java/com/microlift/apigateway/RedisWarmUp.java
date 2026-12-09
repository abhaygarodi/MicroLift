package com.microlift.apigateway;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Opens the connection to Redis while the gateway starts, before it reports ready.
 *
 * <p>The connection is otherwise opened by the first request that needs it. Opening it is
 * the slow part (more so just after start), and a request that runs out of time doing so
 * passes without its rate limit or its token check. Here it costs nothing. If Redis does
 * not answer, the gateway starts anyway (requests still flow without Redis) and the
 * connection is opened again when it is first used.
 */
@Component
public class RedisWarmUp implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RedisWarmUp.class);
    private static final Duration WAIT = Duration.ofSeconds(5);

    private final ReactiveRedisConnectionFactory connections;

    public RedisWarmUp(ReactiveRedisConnectionFactory connections) {
        this.connections = connections;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            ReactiveRedisConnection connection = connections.getReactiveConnection();
            try {
                connection.ping().block(WAIT);
            } finally {
                connection.close();
            }
        } catch (RuntimeException e) {
            log.warn("Redis did not answer at start; the connection is opened again when it is first needed: {}",
                    e.getMessage());
        }
    }
}
