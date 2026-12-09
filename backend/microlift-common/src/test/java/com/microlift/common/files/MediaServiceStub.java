package com.microlift.common.files;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stands in for the media service's internal "what is this file?" call in the tests of the
 * services that accept uploaded files. Like the real one it answers only to the file's
 * owner and to administrators (404 to anyone else), and it records each request so a test
 * can check whose token was passed on.
 */
public final class MediaServiceStub {

    /** Where the stub says its files live; the address a service is expected to store. */
    public static final String API = "https://api.microlift.example";

    private static final Pattern SUBJECT = Pattern.compile("\"sub\"\\s*:\\s*\"(\\d+)\"");

    private final HttpServer server;
    private final Map<String, StubFile> files = new ConcurrentHashMap<>();
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile boolean unavailable;

    /** One request the stub received. */
    public record Call(String request, String authorization) {
    }

    private record StubFile(String id, long ownerId, String purpose, String status) {

        String address() {
            return API + (MediaFiles.CAMPAIGN_IMAGE.equals(purpose) ? "/api/v1/media/files/" : "/api/v1/media/documents/") + id;
        }

        String json() {
            return "{\"id\":\"" + id + "\",\"ownerId\":" + ownerId + ",\"purpose\":\"" + purpose + "\",\"status\":\""
                    + status + "\",\"contentType\":\"application/pdf\",\"sizeBytes\":1024,\"url\":\"" + address() + "\"}";
        }
    }

    private MediaServiceStub(HttpServer server) {
        this.server = server;
    }

    public static MediaServiceStub start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            MediaServiceStub stub = new MediaServiceStub(server);
            server.createContext("/internal/media/files/", exchange -> {
                String authorization = exchange.getRequestHeaders().getFirst("Authorization");
                stub.calls.add(new Call(exchange.getRequestMethod() + " " + exchange.getRequestURI(), authorization));
                StubFile file = stub.files.get(exchange.getRequestURI().getPath().split("/")[4]);
                if (stub.unavailable) {
                    exchange.sendResponseHeaders(503, -1);
                } else if (file == null || !mayRead(authorization, file)) {
                    exchange.sendResponseHeaders(404, -1);
                } else {
                    byte[] body = file.json().getBytes(StandardCharsets.UTF_8);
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

    /** A finished upload of the given purpose by the given user. Returns its address. */
    public String file(String purpose, long ownerId) {
        return add(purpose, ownerId, "READY");
    }

    /** An upload that was announced and never completed. Returns its address. */
    public String unfinishedFile(String purpose, long ownerId) {
        return add(purpose, ownerId, "PENDING");
    }

    /** An address of the right shape for a file that does not exist. */
    public String missingFile() {
        return API + "/api/v1/media/documents/" + UUID.randomUUID();
    }

    /** While set, every question is answered with 503. */
    public void unavailable(boolean value) {
        this.unavailable = value;
    }

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    public void reset() {
        calls.clear();
        unavailable = false;
    }

    public void stop() {
        server.stop(0);
    }

    private String add(String purpose, long ownerId, String status) {
        StubFile file = new StubFile(UUID.randomUUID().toString(), ownerId, purpose, status);
        files.put(file.id(), file);
        return file.address();
    }

    /** Reads the caller out of the token without verifying it; the services under test have done that. */
    private static boolean mayRead(String authorization, StubFile file) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return false;
        }
        String[] parts = authorization.substring(7).split("\\.");
        if (parts.length < 2) {
            return false;
        }
        String claims = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        Matcher subject = SUBJECT.matcher(claims);
        return claims.contains("\"ADMIN\"") || (subject.find() && Long.parseLong(subject.group(1)) == file.ownerId());
    }
}
