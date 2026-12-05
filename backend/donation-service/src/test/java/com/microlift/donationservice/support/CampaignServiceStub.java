package com.microlift.donationservice.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Stands in for the campaign service's internal "may this campaign take a donation?" call
 * and records each request, so a test can check what the donation service asked and with
 * whose token.
 *
 * <p>Most campaign IDs are open and belong to user {@value #SOMEONE_ELSE}. A few are special,
 * and {@link #campaignOwnedBy(long)} gives a campaign that belongs to a chosen user.
 *
 * <p>It also answers the nightly reconciliation's question about raised totals. Unless a
 * test says otherwise, every campaign shows exactly what the ledger holds for it, as a
 * campaign service that applied every event would.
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
    private volatile Function<Long, Long> ledger = campaignId -> null;
    private final Map<Long, Long> raised = new ConcurrentHashMap<>();
    private final Map<Long, Long> raisedOnce = new ConcurrentHashMap<>();
    private final Set<Long> forgotten = ConcurrentHashMap.newKeySet();
    private volatile boolean totalsUnavailable;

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
            server.createContext("/internal/campaigns/raised-totals", exchange -> {
                byte[] body = stub.totals(exchange.getRequestURI().getQuery()).getBytes(StandardCharsets.UTF_8);
                if (stub.totalsUnavailable) {
                    exchange.sendResponseHeaders(503, -1);
                    exchange.close();
                    return;
                }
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

    // ---- raised totals, as the nightly reconciliation reads them ----

    /** Where totals come from unless a test overrides them: the ledger sum of a campaign. */
    public void answersTotalsFrom(Function<Long, Long> ledgerSum) {
        this.ledger = ledgerSum;
    }

    /** From now on this campaign shows the given total, whatever the ledger says. */
    public void showsAsRaised(long campaignId, long raisedMinor) {
        raised.put(campaignId, raisedMinor);
    }

    /** The next answer about this campaign shows the given total; later answers follow the ledger again. */
    public void showsAsRaisedOnce(long campaignId, long raisedMinor) {
        raisedOnce.put(campaignId, raisedMinor);
    }

    /** From now on the campaign service has no such campaign. */
    public void forgets(long campaignId) {
        forgotten.add(campaignId);
    }

    public void totalsUnavailable(boolean unavailable) {
        this.totalsUnavailable = unavailable;
    }

    /** Back to showing what the ledger holds. */
    public void resetTotals() {
        raised.clear();
        raisedOnce.clear();
        forgotten.clear();
        totalsUnavailable = false;
    }

    private String totals(String query) {
        List<String> answers = new ArrayList<>();
        for (String text : query.substring(query.indexOf('=') + 1).split(",")) {
            long id = Long.parseLong(text.trim());
            Long once = raisedOnce.remove(id);
            Long total = once != null ? once : raised.containsKey(id) ? raised.get(id) : ledger.apply(id);
            if (total != null && !forgotten.contains(id)) {
                answers.add("{\"campaignId\":" + id + ",\"raisedMinor\":" + total + ",\"appliedMinor\":" + total + "}");
            }
        }
        return "[" + String.join(",", answers) + "]";
    }

    public String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    /** Every request received so far for one campaign. */
    public List<Call> callsFor(long campaignId) {
        return calls.stream().filter(call -> call.request().endsWith("/internal/campaigns/" + campaignId)).toList();
    }
}
