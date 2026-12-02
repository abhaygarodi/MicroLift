package com.microlift.donationservice.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for the campaign service's internal "may this campaign take a donation?" call
 * and records each request, so a test can check what the donation service asked and with
 * whose token.
 *
 * <p>Most campaign IDs are open and belong to user {@value #SOMEONE_ELSE}. A few are special,
 * and {@link #campaignOwnedBy(long)} gives a campaign that belongs to a chosen user.
 */
public final class CampaignServiceStub {

    /** A campaign that does not exist (404). */
    public static final long MISSING_CAMPAIGN = 404;
    /** A campaign whose lookup makes the campaign service fail (500). */
    public static final long BROKEN_CAMPAIGN = 500;
    /** A campaign that is not accepting donations. */
    public static final long CLOSED_CAMPAIGN = 409;
    /** A campaign owned by user {@value #OWNER_OF_OWN_CAMPAIGN}. */
    public static final long OWN_CAMPAIGN = 777;
    public static final long OWNER_OF_OWN_CAMPAIGN = 4242;
    public static final long SOMEONE_ELSE = 999_999;
    /** A campaign no administrator has approved yet. */
    public static final long UNAPPROVED_CAMPAIGN = 403;
    private static final long OWNED_CAMPAIGNS_START = 5_000_000;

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
                // Path looks like /internal/campaigns/{id}
                long id = Long.parseLong(exchange.getRequestURI().getPath().split("/")[3]);
                stub.calls.add(new Call(exchange.getRequestMethod() + " " + exchange.getRequestURI(),
                        exchange.getRequestHeaders().getFirst("Authorization")));
                if (id == MISSING_CAMPAIGN || id == BROKEN_CAMPAIGN) {
                    exchange.sendResponseHeaders((int) id, -1);
                    exchange.close();
                    return;
                }
                boolean open = id != CLOSED_CAMPAIGN && id != UNAPPROVED_CAMPAIGN;
                long owner = id == OWN_CAMPAIGN ? OWNER_OF_OWN_CAMPAIGN
                        : id >= OWNED_CAMPAIGNS_START ? id - OWNED_CAMPAIGNS_START : SOMEONE_ELSE;
                String state = id == UNAPPROVED_CAMPAIGN ? "PENDING" : open ? "ACTIVE" : "COMPLETED";
                byte[] body = ("{\"id\":" + id + ",\"status\":\"" + state
                        + "\",\"openForDonations\":" + open + ",\"beneficiaryId\":" + owner
                        + ",\"endDate\":\"2099-12-31\",\"title\":\"Campaign " + id + "\"}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An open campaign that belongs to the given user. One per user. */
    public static long campaignOwnedBy(long userId) {
        return OWNED_CAMPAIGNS_START + userId;
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** Every request received so far for one campaign. */
    public List<Call> callsFor(long campaignId) {
        return calls.stream().filter(call -> call.request().endsWith("/internal/campaigns/" + campaignId)).toList();
    }
}
