package com.microlift.common.warmup;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

/**
 * Sends a service a few requests of its own while it starts, before it reports ready, so the
 * first visitor does not pay for loading code, preparing queries and opening connections.
 *
 * <p>On a busy machine a service's first request took 10 to 15 seconds after a start (later
 * ones well under one), long enough for the gateway and the web app to give up on it. Each
 * service lists requests that change nothing ({@code microlift.warm-up.requests}, one per
 * entry: method, path, then an optional JSON body), for example
 * {@code GET /api/v1/campaigns/summary}. Their answers are not looked at: a 401 or 404 warms
 * the same code as a 200 up to that point. A request that fails or takes too long is skipped;
 * the service starts anyway.
 *
 * <p>Requests carry the user agent {@value #USER_AGENT}, so they can be told apart in logs and
 * traces.
 */
public class RequestWarmUp implements ApplicationRunner, Ordered {

    static final String USER_AGENT = "microlift-warm-up";

    private static final Logger log = LoggerFactory.getLogger(RequestWarmUp.class);

    private final Environment environment;
    private final List<String> requests;
    private final Duration timeout;

    public RequestWarmUp(Environment environment, List<String> requests, Duration timeout) {
        this.environment = environment;
        this.requests = List.copyOf(requests);
        this.timeout = timeout;
    }

    @Override
    public void run(ApplicationArguments args) {
        // Set once the web server listens; absent in tests without a server.
        Integer port = environment.getProperty("local.server.port", Integer.class);
        if (port == null || requests.isEmpty()) {
            return;
        }
        long started = System.nanoTime();
        int answered = 0;
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(timeout).build()) {
            for (String request : requests) {
                if (send(http, port, request)) {
                    answered++;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        log.info("Warmed up with {} of {} requests in {} ms", answered, requests.size(),
                Duration.ofNanos(System.nanoTime() - started).toMillis());
    }

    private boolean send(HttpClient http, int port, String request) throws InterruptedException {
        String[] parts = request.trim().split("\\s+", 3);
        if (parts.length < 2 || !parts[1].startsWith("/")) {
            log.warn("Warm-up request not understood, skipped: {}", request);
            return false;
        }
        String method = parts[0].toUpperCase(Locale.ROOT);
        HttpRequest.BodyPublisher body = parts.length == 3
                ? HttpRequest.BodyPublishers.ofString(parts[2]) : HttpRequest.BodyPublishers.noBody();
        long started = System.nanoTime();
        try {
            HttpResponse<Void> response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + parts[1]))
                    .timeout(timeout)
                    .header("User-Agent", USER_AGENT)
                    .header("Content-Type", "application/json")
                    .method(method, body)
                    .build(), HttpResponse.BodyHandlers.discarding());
            log.debug("Warm-up {} {}: {} in {} ms", method, parts[1], response.statusCode(),
                    Duration.ofNanos(System.nanoTime() - started).toMillis());
            return true;
        } catch (IOException | IllegalArgumentException e) {
            log.warn("Warm-up request {} {} failed, skipped: {}", method, parts[1], e.toString());
            return false;
        }
    }

    /** After the other start-up steps (opening connections), so those are warm too. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
