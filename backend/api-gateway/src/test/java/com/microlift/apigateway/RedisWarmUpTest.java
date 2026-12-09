package com.microlift.apigateway;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import reactor.core.publisher.Mono;

class RedisWarmUpTest {

    private final ReactiveRedisConnectionFactory connections = mock(ReactiveRedisConnectionFactory.class);
    private final RedisWarmUp warmUp = new RedisWarmUp(connections);

    @Test
    void opensTheConnectionAtStart() {
        ReactiveRedisConnection connection = mock(ReactiveRedisConnection.class);
        when(connections.getReactiveConnection()).thenReturn(connection);
        when(connection.ping()).thenReturn(Mono.just("PONG"));

        warmUp.run(new DefaultApplicationArguments());

        verify(connection).ping();
        verify(connection).close();
    }

    @Test
    void theGatewayStartsWhenRedisDoesNotAnswer() {
        when(connections.getReactiveConnection())
                .thenThrow(new RedisConnectionFailureException("Unable to connect to Redis"));

        assertThatCode(() -> warmUp.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
    }

    @Test
    void aPingThatFailsDoesNotStopTheGatewayEither() {
        ReactiveRedisConnection connection = mock(ReactiveRedisConnection.class);
        when(connections.getReactiveConnection()).thenReturn(connection);
        when(connection.ping()).thenReturn(Mono.error(new RedisConnectionFailureException("timed out")));

        assertThatCode(() -> warmUp.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
        verify(connection).close();
    }
}
