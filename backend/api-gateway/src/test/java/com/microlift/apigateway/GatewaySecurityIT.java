package com.microlift.apigateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.TestTokens;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Starts the real gateway with every service replaced by one stub. The stub also publishes
 * the test signing key the way the auth service publishes its own, so the gateway's real
 * key download and token check are exercised.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewaySecurityIT {

    private static final String WEB_APP = "https://app.microlift.example";
    private static final Backend BACKEND = Backend.start();

    @DynamicPropertySource
    static void everythingPointsAtTheStub(DynamicPropertyRegistry registry) {
        for (String service : List.of("AUTH", "CAMPAIGN", "DONATION", "MEDIA")) {
            registry.add(service + "_SERVICE_URL", BACKEND::baseUrl);
        }
        registry.add("CORS_ALLOWED_ORIGINS", () -> WEB_APP);
    }

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void forgetEarlierCalls() {
        BACKEND.calls.clear();
    }

    @Test
    void publicPathsNeedNoToken() throws Exception {
        assertThat(send("POST", "/api/auth/login", null).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/auth/register", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/campaigns/active", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/campaigns/completed", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/campaigns/42", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/media/files/picture.png", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/actuator/health", null).statusCode()).isEqualTo(200);
    }

    @Test
    void everythingElseIsStoppedAtTheGatewayWithoutAToken() throws Exception {
        for (String request : List.of("GET /api/campaigns/pending", "POST /api/campaigns", "DELETE /api/campaigns/42",
                "GET /api/campaigns/beneficiary/7", "POST /api/donations/verify", "GET /api/donations/donor/7",
                "PUT /api/payouts/3/approve", "GET /api/payouts", "POST /api/media/upload",
                "GET /api/admin/beneficiaries", "GET /api/auth/users/7", "POST /api/auth/update-kyc")) {
            String[] parts = request.split(" ");
            assertThat(send(parts[0], parts[1], null).statusCode()).as(request).isEqualTo(401);
        }
        assertThat(BACKEND.calls).isEmpty();
    }

    @Test
    void aValidTokenIsLetThroughAndPassedOnToTheService() throws Exception {
        String token = TestTokens.token(7, "DONOR");

        assertThat(send("GET", "/api/donations/donor/7", token).statusCode()).isEqualTo(200);

        assertThat(BACKEND.calls).containsExactly("GET /api/donations/donor/7 [Bearer " + token + "]");
    }

    @Test
    void expiredForgedAndForeignTokensAreRefusedEvenOnPublicPaths() throws Exception {
        for (String bad : List.of(TestTokens.expiredToken(1, "ADMIN"), TestTokens.forgedToken(1, "ADMIN"),
                TestTokens.tokenFromAnotherIssuer(1, "ADMIN"), "not-a-token")) {
            assertThat(send("GET", "/api/payouts", bad).statusCode()).isEqualTo(401);
            assertThat(send("GET", "/api/campaigns/active", bad).statusCode()).isEqualTo(401);
        }
        assertThat(BACKEND.calls).isEmpty();
    }

    @Test
    void internalPathsAndServiceNamesAreNotRoutedEvenForAnAdministrator() throws Exception {
        String admin = TestTokens.token(1, "ADMIN");

        assertThat(send("PUT", "/internal/campaigns/42/funds?amount=100000", admin).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/.well-known/jwks.json", admin).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/campaign-service/api/campaigns/pending", admin).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/actuator/env", admin).statusCode()).isEqualTo(404);
        assertThat(BACKEND.calls).isEmpty();
    }

    @Test
    void onlyTheWebAppsAddressMayCallFromABrowser() throws Exception {
        HttpResponse<String> allowed = preflight(WEB_APP);
        HttpResponse<String> refused = preflight("https://evil.example");

        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains(WEB_APP);
        assertThat(refused.statusCode()).isEqualTo(403);
        assertThat(refused.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }

    @Test
    void apiDocumentationOfEachServiceIsReachableThroughTheGateway() throws Exception {
        assertThat(send("GET", "/api-docs/auth", null).statusCode()).isEqualTo(200);

        assertThat(BACKEND.calls).containsExactly("GET /v3/api-docs [null]");
    }

    private HttpResponse<String> send(String method, String path, String token) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, "GET".equals(method) || "DELETE".equals(method)
                        ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString("{}"))
                .header("Content-Type", "application/json");
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> preflight(String origin) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/donations/verify"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    /** One HTTP server playing every service behind the gateway. */
    private static final class Backend {

        private final HttpServer server;
        private final List<String> calls = new CopyOnWriteArrayList<>();

        private Backend(HttpServer server) {
            this.server = server;
        }

        static Backend start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
                Backend backend = new Backend(server);
                server.createContext("/", exchange -> {
                    String path = exchange.getRequestURI().toString();
                    boolean keys = path.equals("/.well-known/jwks.json");
                    if (!keys) {
                        backend.calls.add(exchange.getRequestMethod() + " " + path
                                + " [" + exchange.getRequestHeaders().getFirst("Authorization") + "]");
                    }
                    byte[] body = (keys ? TestTokens.publicJwkSetJson() : "{}").getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.getRequestBody().readAllBytes();
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                });
                server.start();
                return backend;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        String baseUrl() {
            return "http://localhost:" + server.getAddress().getPort();
        }
    }
}
