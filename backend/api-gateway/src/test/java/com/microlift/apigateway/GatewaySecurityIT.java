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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;

/**
 * Starts the real gateway with every service replaced by one stub. The stub also publishes
 * the test signing key the way the auth service publishes its own, so the gateway's real
 * key download and token check are exercised.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewaySecurityIT {

    private static final String WEB_APP = "https://app.microlift.example";
    /** The stub answers requests under this path only after SLOW_ANSWER, longer than the gateway waits here. */
    private static final String SLOW_PATH = "/api/v1/campaigns/slow";
    private static final Duration SLOW_ANSWER = Duration.ofSeconds(5);
    private static final Duration GATEWAY_WAITS = Duration.ofSeconds(1);
    private static final Backend BACKEND = Backend.start();

    /** A real Redis for the request counters and the cancelled-token list. */
    @SuppressWarnings("resource")
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        REDIS.start();
    }

    @DynamicPropertySource
    static void everythingPointsAtTheStub(DynamicPropertyRegistry registry) {
        for (String service : List.of("AUTH", "CAMPAIGN", "DONATION", "MEDIA")) {
            registry.add(service + "_SERVICE_URL", BACKEND::baseUrl);
        }
        registry.add("CORS_ALLOWED_ORIGINS", () -> WEB_APP);
        registry.add("REDIS_HOST", REDIS::getHost);
        registry.add("REDIS_PORT", () -> REDIS.getMappedPort(6379));
        // As behind a load balancer: the client address comes from X-Forwarded-For, which
        // lets each test below appear as a different visitor.
        registry.add("TRUSTED_PROXY_HOPS", () -> 1);
        registry.add("GATEWAY_RESPONSE_TIMEOUT", () -> GATEWAY_WAITS.toMillis() + "ms");
    }

    @Value("${local.server.port}")
    private int port;

    @Value("${local.management.port}")
    private int managementPort;

    @Autowired
    private ReactiveStringRedisTemplate redis;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void forgetEarlierCalls() {
        BACKEND.calls.clear();
    }

    @Test
    void publicPathsNeedNoToken() throws Exception {
        assertThat(send("POST", "/api/v1/auth/login", null).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/v1/auth/register", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/campaigns/active", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/campaigns/completed", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/campaigns/summary", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/campaigns/42", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/api/v1/media/files/picture.png", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/readyz", null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/livez", null).statusCode()).isEqualTo(200);
    }

    @Test
    void metricsAndTheFullHealthReportAnswerOnlyOnTheManagementPort() throws Exception {
        // The load balancer sends everything on the gateway's own port here: no metrics on it.
        assertThat(send("GET", "/actuator/prometheus", null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/actuator/health", null).statusCode()).isEqualTo(404);

        HttpResponse<String> metrics = http.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains("application=\"api-gateway\"");
        assertThat(BACKEND.calls).isEmpty();
    }

    @Test
    void everythingElseIsStoppedAtTheGatewayWithoutAToken() throws Exception {
        for (String request : List.of("GET /api/v1/campaigns/pending", "GET /api/v1/campaigns/payable", "POST /api/v1/campaigns",
                "DELETE /api/v1/campaigns/42",
                "GET /api/v1/campaigns/beneficiary/7", "POST /api/v1/donations/orders", "GET /api/v1/donations/donor/7",
                "PUT /api/v1/payouts/3/approve", "GET /api/v1/payouts", "POST /api/v1/media/uploads",
                "GET /api/v1/admin/beneficiaries", "GET /api/v1/auth/users/7", "POST /api/v1/auth/update-kyc")) {
            String[] parts = request.split(" ");
            assertThat(send(parts[0], parts[1], null).statusCode()).as(request).isEqualTo(401);
        }
        assertThat(BACKEND.calls).isEmpty();
    }

    @Test
    void aValidTokenIsLetThroughAndPassedOnToTheService() throws Exception {
        String token = TestTokens.token(7, "DONOR");

        assertThat(send("GET", "/api/v1/donations/donor/7", token).statusCode()).isEqualTo(200);

        assertThat(BACKEND.calls).containsExactly("GET /api/v1/donations/donor/7 [Bearer " + token + "]");
    }

    @Test
    void expiredForgedAndForeignTokensAreRefusedEvenOnPublicPaths() throws Exception {
        for (String bad : List.of(TestTokens.expiredToken(1, "ADMIN"), TestTokens.forgedToken(1, "ADMIN"),
                TestTokens.tokenFromAnotherIssuer(1, "ADMIN"), "not-a-token")) {
            assertThat(send("GET", "/api/v1/payouts", bad).statusCode()).isEqualTo(401);
            assertThat(send("GET", "/api/v1/campaigns/active", bad).statusCode()).isEqualTo(401);
        }
        assertThat(BACKEND.calls).isEmpty();
    }

    @Test
    void internalPathsAndServiceNamesAreNotRoutedEvenForAnAdministrator() throws Exception {
        String admin = TestTokens.token(1, "ADMIN");

        assertThat(send("PUT", "/internal/campaigns/42/funds?amount=100000", admin).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/internal/users/42/identity", admin).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/.well-known/jwks.json", admin).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/campaign-service/api/v1/campaigns/pending", admin).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/actuator/env", admin).statusCode()).isEqualTo(404);
        assertThat(BACKEND.calls).isEmpty();
    }

    @Test
    void theApiAnswersOnlyUnderItsVersion() throws Exception {
        String admin = TestTokens.token(1, "ADMIN");

        for (String request : List.of("GET /api/campaigns/active", "GET /api/auth/users/1", "GET /api/admin/audit",
                "GET /api/donations/donor/1", "GET /api/payouts", "GET /api/media/files/picture.png",
                "GET /api/reconciliation/runs", "POST /api/webhooks/razorpay", "GET /api/v2/campaigns/active")) {
            String[] parts = request.split(" ");
            assertThat(send(parts[0], parts[1], admin).statusCode()).as(request).isEqualTo(404);
        }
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
    void aTokenCancelledAtLogoutIsRefusedWhileOthersStillWork() throws Exception {
        String cancelled = TestTokens.token(21, "DONOR");
        String untouched = TestTokens.token(21, "DONOR");
        redis.opsForValue().set("microlift:denylist:jti:" + TestTokens.idOf(cancelled), "1", Duration.ofMinutes(5)).block();

        HttpResponse<String> refused = send("GET", "/api/v1/donations/donor/21", cancelled);

        assertThat(refused.statusCode()).isEqualTo(401);
        assertThat(refused.headers().firstValue("WWW-Authenticate")).hasValueSatisfying(
                header -> assertThat(header).contains("revoked"));
        assertThat(send("GET", "/api/v1/donations/donor/21", untouched).statusCode()).isEqualTo(200);
        assertThat(BACKEND.calls).hasSize(1);
    }

    @Test
    void everyTokenOfADeletedAccountIsRefused() throws Exception {
        String ofDeletedUser = TestTokens.token(22, "BENEFICIARY");
        String ofAnotherUser = TestTokens.token(23, "BENEFICIARY");
        long now = Instant.now().getEpochSecond();
        redis.opsForValue().set("microlift:denylist:user:22", String.valueOf(now), Duration.ofMinutes(5)).block();
        // A cut-off far in the past cancels nothing issued since.
        redis.opsForValue().set("microlift:denylist:user:23", String.valueOf(now - 3600), Duration.ofMinutes(5)).block();

        assertThat(send("GET", "/api/v1/campaigns/beneficiary/22", ofDeletedUser).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/v1/campaigns/beneficiary/23", ofAnotherUser).statusCode()).isEqualTo(200);
    }

    @Test
    void aTokenIssuedRightAfterAllWereCancelledWorksEvenWithinTheSameSecond() throws Exception {
        // What happens at a password reset: every token is cancelled, then the user signs in again at once.
        String before = TestTokens.token(24, "DONOR");
        Thread.sleep(5);
        redis.opsForValue().set("microlift:denylist:user:24", String.valueOf(System.currentTimeMillis()),
                Duration.ofMinutes(5)).block();
        Thread.sleep(5);
        String after = TestTokens.token(24, "DONOR");

        assertThat(send("GET", "/api/v1/donations/donor/24", before).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/v1/donations/donor/24", after).statusCode()).isEqualTo(200);
    }

    @Test
    void signInAttemptsFromOneAddressAreLimited() throws Exception {
        List<Integer> statuses = new ArrayList<>();
        for (int attempt = 0; attempt < 25; attempt++) {
            statuses.add(sendFrom("203.0.113.9", "POST", "/api/v1/auth/login").statusCode());
        }

        // The budget is ten at once, refilled at one per second.
        assertThat(statuses.subList(0, 10)).containsOnly(200);
        assertThat(statuses).contains(429);
        assertThat(statuses.stream().filter(status -> status == 200).count()).isLessThan(20);
        // A different visitor is not affected, and the general limit is far higher.
        assertThat(sendFrom("203.0.113.10", "POST", "/api/v1/auth/login").statusCode()).isEqualTo(200);
        assertThat(sendFrom("203.0.113.9", "GET", "/api/v1/campaigns/active").statusCode()).isEqualTo(200);
    }

    @Test
    void theRefreshEndpointIsPublicButCountedWithSignIn() throws Exception {
        assertThat(sendFrom("203.0.113.20", "POST", "/api/v1/auth/refresh").statusCode()).isEqualTo(200);
        assertThat(BACKEND.calls).containsExactly("POST /api/v1/auth/refresh [null]");
    }

    @Test
    void paymentNotificationsHaveABudgetOfTheirOwnAboveTheOneForVisitors() throws Exception {
        // More notifications at once than a visitor may send requests (a burst of 40)
        int notifications = 60;
        List<HttpResponse<String>> answers = new ArrayList<>();
        for (int notification = 0; notification < notifications; notification++) {
            answers.add(sendFrom("203.0.113.30", "POST", "/api/v1/webhooks/razorpay"));
        }

        assertThat(answers).allSatisfy(answer -> {
            assertThat(answer.statusCode()).isEqualTo(200);
            // Counted against the notifications' budget, not a visitor's: the requests come
            // quickly enough that a visitor's budget could keep up, so only the header tells.
            assertThat(answer.headers().firstValue("X-RateLimit-Burst-Capacity")).contains("300");
        });
        assertThat(BACKEND.calls).hasSize(notifications).allMatch(call -> call.equals("POST /api/v1/webhooks/razorpay [null]"));
        // A visitor's request from the same address is counted against a visitor's budget.
        HttpResponse<String> visitor = sendFrom("203.0.113.30", "GET", "/api/v1/campaigns/active");
        assertThat(visitor.statusCode()).isEqualTo(200);
        assertThat(visitor.headers().firstValue("X-RateLimit-Burst-Capacity")).contains("40");
        // Only Razorpay's POST is public; nothing else is served under that path.
        assertThat(sendFrom("203.0.113.30", "GET", "/api/v1/webhooks/razorpay").statusCode()).isEqualTo(401);
    }

    @Test
    void aServiceThatDoesNotAnswerInTimeGetsTheCallerA504InsteadOfAWait() throws Exception {
        String token = TestTokens.token(31, "DONOR");
        Instant start = Instant.now();

        HttpResponse<String> answer = send("GET", SLOW_PATH, token);

        Duration waited = Duration.between(start, Instant.now());
        assertThat(answer.statusCode()).isEqualTo(504);
        assertThat(waited).isGreaterThanOrEqualTo(GATEWAY_WAITS).isLessThan(SLOW_ANSWER);
        // A quick answer right after is not affected.
        assertThat(send("GET", "/api/v1/campaigns/active", null).statusCode()).isEqualTo(200);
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

    /** A request as it arrives through a load balancer that saw the given client address. */
    private HttpResponse<String> sendFrom(String clientAddress, String method, String path)
            throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, "GET".equals(method)
                        ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString("{}"))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", clientAddress)
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> preflight(String origin) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/donations/orders"))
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
                // One thread per request, so a slow answer does not hold up the others.
                server.setExecutor(Executors.newCachedThreadPool());
                server.createContext("/", exchange -> {
                    String path = exchange.getRequestURI().toString();
                    boolean keys = path.equals("/.well-known/jwks.json");
                    if (!keys) {
                        backend.calls.add(exchange.getRequestMethod() + " " + path
                                + " [" + exchange.getRequestHeaders().getFirst("Authorization") + "]");
                    }
                    if (path.startsWith(SLOW_PATH)) {
                        sleep(SLOW_ANSWER);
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

        private static void sleep(Duration duration) {
            try {
                Thread.sleep(duration);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
