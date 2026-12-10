package com.microlift.apigateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class RequestDeadlineFilterTest {

    private static final Duration WAIT_AT_MOST = Duration.ofSeconds(5);

    private final RequestDeadlineFilter filter = new RequestDeadlineFilter(Duration.ofMillis(100));
    private final MockServerWebExchange exchange =
            MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/donations/orders"));

    @Test
    void aRequestStillUnansweredAtTheDeadlineGets504() {
        filter.filter(exchange, stuck -> Mono.never()).block(WAIT_AT_MOST);

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);
    }

    @Test
    void anAnswerInTimeIsLeftAlone() {
        filter.filter(exchange, answered -> {
            answered.getResponse().setStatusCode(HttpStatus.CREATED);
            return answered.getResponse().setComplete();
        }).block(WAIT_AT_MOST);

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void anAnswerAlreadyUnderwayKeepsItsStatusButIsStopped() {
        filter.filter(exchange, streaming -> {
            streaming.getResponse().setStatusCode(HttpStatus.OK);
            // The first piece goes out (which commits the answer), then the rest never comes.
            DataBuffer firstPiece = streaming.getResponse().bufferFactory()
                    .wrap("{\"items\":[".getBytes(StandardCharsets.UTF_8));
            return streaming.getResponse().writeWith(Flux.concat(Mono.just(firstPiece), Flux.never()));
        }).block(WAIT_AT_MOST);

        assertThat(exchange.getResponse().isCommitted()).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
