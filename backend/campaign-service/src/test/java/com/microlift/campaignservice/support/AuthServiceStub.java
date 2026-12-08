package com.microlift.campaignservice.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the auth service's internal "has this beneficiary's identity been checked?"
 * call. Every account is VERIFIED unless a test says otherwise, so tests that are not about the
 * identity check can approve campaigns. Each request is recorded, so a test can check whose
 * token was passed on.
 */
public final class AuthServiceStub {

    private static final String MISSING = "MISSING";

    private final HttpServer server;
    private final Map<Long, String> statuses = new ConcurrentHashMap<>();
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile boolean unavailable;

    /** One request the stub received. */
    public record Call(String request, String authorization) {
    }

    private AuthServiceStub(HttpServer server) {
        this.server = server;
    }

    public static AuthServiceStub start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            AuthServiceStub stub = new AuthServiceStub(server);
            server.createContext("/internal/users/", exchange -> {
                stub.calls.add(new Call(exchange.getRequestMethod() + " " + exchange.getRequestURI(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
                // /internal/users/{id}/identity
                long userId = Long.parseLong(exchange.getRequestURI().getPath().split("/")[3]);
                String status = stub.statuses.getOrDefault(userId, "VERIFIED");
                if (stub.unavailable) {
                    exchange.sendResponseHeaders(503, -1);
                } else if (MISSING.equals(status)) {
                    exchange.sendResponseHeaders(404, -1);
                } else {
                    byte[] body = ("{\"userId\":" + userId + ",\"role\":\"BENEFICIARY\",\"kycStatus\":\"" + status + "\"}")
                            .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
                exchange.close();
            });
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String url() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** Sets where this account's identity check stands: PENDING, VERIFIED or REJECTED. */
    public void identity(long userId, String status) {
        statuses.put(userId, status);
    }

    /** Answers 404 for this account, as for one that has been removed. */
    public void noAccount(long userId) {
        statuses.put(userId, MISSING);
    }

    /** While set, every question is answered with 503. */
    public void unavailable(boolean value) {
        this.unavailable = value;
    }

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    /** Statuses are kept: every test uses its own user IDs. */
    public void reset() {
        calls.clear();
        unavailable = false;
    }

    public void stop() {
        server.stop(0);
    }
}
