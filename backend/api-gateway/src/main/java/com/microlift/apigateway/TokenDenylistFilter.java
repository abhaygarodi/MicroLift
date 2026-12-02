package com.microlift.apigateway;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Refuses access tokens that were cancelled before they expired: at logout, or for every
 * token of a user whose account was deleted or whose password changed.
 *
 * <p>The auth service writes the entries to Redis (see {@code TokenDenylist} there); the key
 * names here must match. The filter runs after the token itself has been verified.
 *
 * <p>If Redis cannot be reached in time the request is let through. A cancelled token then
 * works until it expires, at most one access-token lifetime, which is preferable to the
 * whole API failing with Redis.
 */
@Component
public class TokenDenylistFilter implements WebFilter {

    static final String TOKEN_KEY = "microlift:denylist:jti:";
    static final String USER_KEY = "microlift:denylist:user:";
    /** The claim holding the issue time in milliseconds (JwtClaims.ISSUED_AT_MILLIS in the services). */
    static final String ISSUED_AT_MILLIS = "iat_ms";
    /** Stored cancellation times below this are whole seconds, written before milliseconds were used. */
    private static final long SMALLEST_MILLIS_VALUE = 100_000_000_000L;

    private static final Logger log = LoggerFactory.getLogger(TokenDenylistFilter.class);

    private final ReactiveStringRedisTemplate redis;
    private final Duration timeout;

    public TokenDenylistFilter(ReactiveStringRedisTemplate redis,
            @Value("${microlift.gateway.denylist-timeout:300ms}") Duration timeout) {
        this.redis = redis;
        this.timeout = timeout;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .flatMap(authentication -> isCancelled(authentication.getToken()))
                .defaultIfEmpty(false)
                .flatMap(cancelled -> cancelled ? refuse(exchange) : chain.filter(exchange));
    }

    private Mono<Boolean> isCancelled(Jwt token) {
        Mono<Boolean> thisToken = token.getId() == null
                ? Mono.just(false) : redis.hasKey(TOKEN_KEY + token.getId());
        Mono<Boolean> allOfTheUser = redis.opsForValue().get(USER_KEY + token.getSubject())
                .map(cancelledAt -> issuedAtOrBefore(token, cancelledAt))
                .defaultIfEmpty(false);
        return Mono.zip(thisToken, allOfTheUser, (one, all) -> one || all)
                .timeout(timeout)
                .onErrorResume(error -> {
                    log.error("Could not check the token denylist; letting the request through: {}", error.toString());
                    return Mono.just(false);
                });
    }

    /**
     * Was the token issued at or before the moment all of its user's tokens were cancelled?
     * Both moments are compared in milliseconds. Where only whole seconds are known the
     * doubt goes against the token: it counts as issued at the start of its second, and a
     * cancellation stored in seconds counts as made at the end of that second.
     */
    static boolean issuedAtOrBefore(Jwt token, String storedCancellation) {
        long cancelledAt;
        try {
            cancelledAt = Long.parseLong(storedCancellation);
        } catch (NumberFormatException e) {
            return false;
        }
        if (cancelledAt < SMALLEST_MILLIS_VALUE) {
            cancelledAt = cancelledAt * 1000 + 999;
        }
        Object issuedAtMillis = token.getClaim(ISSUED_AT_MILLIS);
        if (issuedAtMillis instanceof Number precise) {
            return precise.longValue() <= cancelledAt;
        }
        return token.getIssuedAt() == null || token.getIssuedAt().toEpochMilli() <= cancelledAt;
    }

    private static Mono<Void> refuse(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE,
                "Bearer error=\"invalid_token\", error_description=\"The token has been revoked\"");
        return exchange.getResponse().setComplete();
    }
}
