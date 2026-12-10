package com.microlift.apigateway;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * Gives every request a deadline: one still unanswered when it passes gets 504, and whatever
 * was still running for it is cancelled.
 *
 * <p>The call to a service has its own, shorter limit (the HTTP client's response timeout).
 * This one also covers the gateway's own steps before that call (token check, cancelled-token
 * check, rate limit), where requests were seen to wait 50-60 seconds in load tests without
 * reaching a service. It runs before every other filter. The warning names the request, so
 * the trace of one that ran out of time can be found.
 */
@Component
public class RequestDeadlineFilter implements WebFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RequestDeadlineFilter.class);

    private final Duration deadline;

    public RequestDeadlineFilter(@Value("${microlift.gateway.request-deadline:20s}") Duration deadline) {
        this.deadline = deadline;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return chain.filter(exchange).timeout(deadline, Mono.defer(() -> answerTooLate(exchange)));
    }

    private Mono<Void> answerTooLate(ServerWebExchange exchange) {
        // The path only: a query string could carry something private.
        log.warn("No answer within {} for {} {}; the request was stopped", deadline,
                exchange.getRequest().getMethod(), exchange.getRequest().getPath());
        ServerHttpResponse response = exchange.getResponse();
        if (response.isCommitted()) {
            // The answer had already started; its status can no longer change.
            return Mono.empty();
        }
        response.setStatusCode(HttpStatus.GATEWAY_TIMEOUT);
        return response.setComplete();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
