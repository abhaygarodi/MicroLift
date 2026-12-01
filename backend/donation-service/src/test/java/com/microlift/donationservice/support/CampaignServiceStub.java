package com.microlift.donationservice.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the campaign service. It answers the add-funds call and records it, so a
 * test can check what the donation service sent.
 *
 * <p>Campaign {@value #MISSING_CAMPAIGN} does not exist (404) and campaign
 * {@value #BROKEN_CAMPAIGN} makes the stub fail (500).
 */
public final class CampaignServiceStub {

    public static final long MISSING_CAMPAIGN = 404;
    public static final long BROKEN_CAMPAIGN = 500;

    private final HttpServer server;
    private final List<String> calls = new CopyOnWriteArrayList<>();

    private CampaignServiceStub(HttpServer server) {
        this.server = server;
    }

    public static CampaignServiceStub start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            CampaignServiceStub stub = new CampaignServiceStub(server);
            server.createContext("/api/campaigns/", exchange -> {
                // Path looks like /api/campaigns/{id}/add-funds
                String id = exchange.getRequestURI().getPath().split("/")[3];
                int status = switch (id) {
                    case "404" -> 404;
                    case "500" -> 500;
                    default -> 200;
                };
                stub.calls.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
            });
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** Every request received so far, as "METHOD path?query". */
    public List<String> calls() {
        return List.copyOf(calls);
    }
}
