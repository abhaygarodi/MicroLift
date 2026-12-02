package com.microlift.apigateway;

import java.net.InetSocketAddress;
import java.security.Principal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.support.ipresolver.RemoteAddressResolver;
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

/**
 * Decides whose request count a request adds to. The limits themselves are in
 * application.yml; the counters live in Redis, so every gateway instance shares them.
 */
@Configuration
public class RateLimitConfig {

    /**
     * How many proxies in front of the gateway are ours (the load balancer). With 0 the
     * address of the connection is used and X-Forwarded-For is ignored, because a client
     * could put anything in it. With 1 the last entry of X-Forwarded-For is used, which is
     * the address our own load balancer saw.
     */
    private final RemoteAddressResolver addressResolver;

    public RateLimitConfig(@Value("${microlift.gateway.trusted-proxy-hops:0}") int trustedProxyHops) {
        // The interface's own default reads the address of the connection.
        this.addressResolver = trustedProxyHops > 0
                ? XForwardedRemoteAddressResolver.maxTrustedIndex(trustedProxyHops)
                : new RemoteAddressResolver() { };
    }

    /** A signed-in user is counted by user ID, wherever they connect from; everyone else by address. */
    @Bean
    @Primary
    public KeyResolver clientKeyResolver() {
        return exchange -> exchange.getPrincipal()
                .map(Principal::getName)
                .map(userId -> "user:" + userId)
                .switchIfEmpty(Mono.fromSupplier(() -> "ip:" + address(addressResolver.resolve(exchange))));
    }

    /** Sign-in, registration and token renewal are counted by address only: there is no user yet. */
    @Bean
    public KeyResolver addressKeyResolver() {
        return exchange -> Mono.just("ip:" + address(addressResolver.resolve(exchange)));
    }

    private static String address(InetSocketAddress address) {
        return address == null || address.getAddress() == null ? "unknown" : address.getAddress().getHostAddress();
    }
}
