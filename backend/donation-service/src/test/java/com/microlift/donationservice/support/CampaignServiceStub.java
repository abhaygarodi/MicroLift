package com.microlift.donationservice.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the campaign service. It answers the internal funds call and records it, so
 * a test can check what the donation service sent.
 *
 * <p>Campaign {@value #MISSING_CAMPAIGN} does not exist (404) and campaign
 * {@value #BROKEN_CAMPAIGN} makes the stub fail (500).
 */
public final class CampaignServiceStub {

    public static final long MISSING_CAMPAIGN = 404;
    public static final long BROKEN_CAMPAIGN = 500;

    private final HttpServer server;
    private final List<Call> calls = new CopyOnWriteArrayList<>();

    /** One request the stub received. */
    public record Call(String request, String authorization) {
    }

    private CampaignServiceStub(HttpServer server) {
        this.server = server;
    }

    public static CampaignServiceStub start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            CampaignServiceStub stub = new CampaignServiceStub(server);
            server.createContext("/internal/campaigns/", exchange -> {
                // Path looks like /internal/campaigns/{id}/funds
                String id = exchange.getRequestURI().getPath().split("/")[3];
                int status = switch (id) {
                    case "404" -> 404;
                    case "500" -> 500;
                    default -> 200;
                };
                stub.calls.add(new Call(exchange.getRequestMethod() + " " + exchange.getRequestURI(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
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

    /** Every request received so far for one campaign. */
    public List<Call> callsFor(long campaignId) {
        return calls.stream().filter(call -> call.request().contains("/internal/campaigns/" + campaignId + "/")).toList();
    }
}
