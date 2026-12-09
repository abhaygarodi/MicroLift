package com.microlift.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;

class RedisWarmUpTest {

    private final RedisConnectionFactory connections = mock(RedisConnectionFactory.class);
    private final RedisWarmUp warmUp = new RedisWarmUp(connections);

    @Test
    void opensTheConnectionAtStart() {
        RedisConnection connection = mock(RedisConnection.class);
        when(connections.getConnection()).thenReturn(connection);

        warmUp.run(new DefaultApplicationArguments());

        verify(connection).ping();
        verify(connection).close();
    }

    @Test
    void theServiceStartsWhenRedisDoesNotAnswer() {
        when(connections.getConnection()).thenThrow(new RedisConnectionFailureException("Unable to connect to Redis"));

        assertThatCode(() -> warmUp.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
    }
}
