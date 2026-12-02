package com.microlift.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Makes access tokens stop working before they expire, by writing short-lived entries to
 * Redis that the gateway checks on every request.
 *
 * <p>Two kinds of entry, both removed by Redis once no affected token can still be valid:
 * <ul>
 *   <li>{@code microlift:denylist:jti:<id>}: one token, written at logout;</li>
 *   <li>{@code microlift:denylist:user:<id>}: every token of a user issued before the stored
 *       second, written when an account is deleted or its password changes.</li>
 * </ul>
 * The gateway uses the same key names (see {@code TokenDenylistFilter} there).
 *
 * <p>If Redis cannot be reached the entry is lost and the token stays usable until it
 * expires, at most one access-token lifetime. Sessions are still ended, because refresh
 * tokens are revoked in the database.
 */
@Component
public class TokenDenylist {

    static final String TOKEN_KEY = "microlift:denylist:jti:";
    static final String USER_KEY = "microlift:denylist:user:";

    private static final Logger log = LoggerFactory.getLogger(TokenDenylist.class);

    private final StringRedisTemplate redis;
    private final Duration accessTokenLifetime;
    private final Clock clock;

    @Autowired
    public TokenDenylist(StringRedisTemplate redis,
            @Value("${microlift.security.jwt.access-ttl:15m}") Duration accessTokenLifetime) {
        this(redis, accessTokenLifetime, Clock.systemUTC());
    }

    TokenDenylist(StringRedisTemplate redis, Duration accessTokenLifetime, Clock clock) {
        this.redis = redis;
        this.accessTokenLifetime = accessTokenLifetime;
        this.clock = clock;
    }

    /** Stops one access token from being accepted for the rest of its life. */
    public void revoke(String tokenId, Instant expiresAt) {
        if (tokenId == null || expiresAt == null) {
            return;
        }
        Duration remaining = Duration.between(clock.instant(), expiresAt);
        if (remaining.isNegative() || remaining.isZero()) {
            return;
        }
        write(TOKEN_KEY + tokenId, "1", remaining);
    }

    /**
     * Stops every access token a user holds right now from being accepted. The moment is
     * stored in milliseconds: a token issued after it, even within the same second (signing
     * in straight after a password reset), is a new token and must work.
     */
    public void revokeAllFor(Long userId) {
        // One extra minute covers the clock difference the token validators allow.
        write(USER_KEY + userId, String.valueOf(clock.instant().toEpochMilli()), accessTokenLifetime.plusMinutes(1));
    }

    private void write(String key, String value, Duration timeToLive) {
        try {
            redis.opsForValue().set(key, value, timeToLive);
        } catch (DataAccessException e) {
            log.error("Could not write a token revocation to Redis; the token stays valid until it expires: {}",
                    e.getMessage());
        }
    }
}
