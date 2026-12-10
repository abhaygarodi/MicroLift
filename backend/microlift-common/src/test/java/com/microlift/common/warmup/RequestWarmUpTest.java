package com.microlift.common.warmup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

class RequestWarmUpTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final List<String> received = new CopyOnWriteArrayList<>();
    private HttpServer service;

    @BeforeEach
    void startTheService() throws IOException {
        service = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        service.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(exchange.getRequestMethod() + " " + exchange.getRequestURI()
                    + (body.isEmpty() ? "" : " " + body)
                    + " [" + exchange.getRequestHeaders().getFirst("User-Agent") + "]");
            // Answers are not looked at: a refusal warms the same code up to that point.
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        service.start();
    }

    @AfterEach
    void stopTheService() {
        service.stop(0);
    }

    @Test
    void sendsEachListedRequestToTheServiceItself() {
        RequestWarmUp warmUp = new RequestWarmUp(listeningOn(service.getAddress().getPort()), List.of(
                "GET /api/v1/campaigns/summary",
                "get /api/v1/campaigns/active?size=6",
                "POST /api/v1/auth/login {\"email\": \"warm-up@microlift.invalid\", \"password\": \"x\"}"), TIMEOUT);

        warmUp.run(new DefaultApplicationArguments());

        assertThat(received).containsExactly(
                "GET /api/v1/campaigns/summary [microlift-warm-up]",
                "GET /api/v1/campaigns/active?size=6 [microlift-warm-up]",
                "POST /api/v1/auth/login {\"email\": \"warm-up@microlift.invalid\", \"password\": \"x\"} [microlift-warm-up]");
    }

    @Test
    void skipsWhatItCannotReadOrSendAndTheServiceStartsAnyway() throws IOException {
        int nobodyListens;
        try (ServerSocket socket = new ServerSocket(0)) {
            nobodyListens = socket.getLocalPort();
        }
        RequestWarmUp toNowhere = new RequestWarmUp(listeningOn(nobodyListens),
                List.of("GET /api/v1/campaigns/summary"), TIMEOUT);
        RequestWarmUp unreadable = new RequestWarmUp(listeningOn(service.getAddress().getPort()),
                List.of("summary", "GET no-slash", "GET /api/v1/campaigns/summary"), TIMEOUT);

        assertThatCode(() -> toNowhere.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
        unreadable.run(new DefaultApplicationArguments());

        assertThat(received).containsExactly("GET /api/v1/campaigns/summary [microlift-warm-up]");
    }

    @Test
    void doesNothingWithoutAWebServer() {
        RequestWarmUp warmUp = new RequestWarmUp(new MockEnvironment(), List.of("GET /api/v1/campaigns/summary"), TIMEOUT);

        warmUp.run(new DefaultApplicationArguments());

        assertThat(received).isEmpty();
    }

    private static MockEnvironment listeningOn(int port) {
        return new MockEnvironment().withProperty("local.server.port", String.valueOf(port));
    }
}
