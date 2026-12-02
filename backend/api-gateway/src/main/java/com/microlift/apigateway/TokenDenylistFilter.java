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

    private static boolean issuedAtOrBefore(Jwt token, String epochSecond) {
        try {
            return token.getIssuedAt() == null || token.getIssuedAt().getEpochSecond() <= Long.parseLong(epochSecond);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static Mono<Void> refuse(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE,
                "Bearer error=\"invalid_token\", error_description=\"The token has been revoked\"");
        return exchange.getResponse().setComplete();
    }
}
