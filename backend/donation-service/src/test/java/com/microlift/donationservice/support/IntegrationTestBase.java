package com.microlift.donationservice.support;

import com.microlift.common.events.DonationEvent;
import com.microlift.common.security.TestJwtDecoderConfig;
import com.microlift.common.security.TestTokens;
import com.microlift.donationservice.payments.HmacSignatures;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/**
 * Starts the whole service on a random port against real MySQL and RabbitMQ containers,
 * trusting tokens from {@link TestTokens}, with the campaign service replaced by
 * {@link CampaignServiceStub} and the payment provider by the stand-in. Every subclass
 * shares one application, database and broker, so tests must use their own data.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "microlift.payments.gateway=fake",
    "microlift.payments.fake.signing-secret=" + IntegrationTestBase.SIGNING_SECRET,
    "microlift.outbox.poll-interval-ms=200",
    // The job that settles pending donations is run by the tests that are about it, not by the clock.
    "microlift.payments.reconcile.interval-ms=86400000",
    // Nor does the nightly reconciliation start by itself. A differing total is looked at again quickly.
    "microlift.reconciliation.cron=-",
    "microlift.reconciliation.confirm-after=300ms",
    // The provider's list of payments comes two to a page, so a few donations take several pages.
    "microlift.reconciliation.provider-page-size=2",
    "microlift.reconciliation.provider-retry-pause=10ms"})
@Import({ContainersConfig.class, TestJwtDecoderConfig.class})
public abstract class IntegrationTestBase {

    /** The secret the stand-in provider signs with, so tests can sign notifications as the provider would. */
    public static final String SIGNING_SECRET = "integration-test-signing-secret";

    protected static final CampaignServiceStub CAMPAIGN_SERVICE = CampaignServiceStub.start();

    protected static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    protected static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_LIST =
            new ParameterizedTypeReference<>() {
            };

    /** An administrator token, for setting up data. */
    protected static final String ADMIN = TestTokens.token(1, "ADMIN");

    private static final AtomicLong IDS = new AtomicLong(1000);
    /** Everything read from the observer queue so far, shared by all tests of the run. */
    private static final List<DonationEvent> PUBLISHED = new CopyOnWriteArrayList<>();

    @DynamicPropertySource
    static void campaignServiceAddress(DynamicPropertyRegistry registry) {
        registry.add("microlift.services.campaign.url", CAMPAIGN_SERVICE::baseUrl);
    }

    @Value("${local.server.port}")
    protected int port;

    @Autowired
    protected RabbitTemplate rabbit;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected ObjectMapper json;

    protected RestClient http;

    @BeforeEach
    void campaignTotalsFollowTheLedger() {
        CAMPAIGN_SERVICE.answersTotalsFrom(campaignId -> jdbc.queryForObject(
                "SELECT COALESCE(SUM(amount_minor), 0) FROM donations WHERE campaign_id = ? AND status = 'CAPTURED'",
                Long.class, campaignId));
    }

    @BeforeEach
    void client() {
        // Error statuses are returned, not thrown, so tests can assert on them.
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    /** A user or campaign ID no other test uses (and never one of the stub's special IDs). */
    protected static long newId() {
        return IDS.incrementAndGet();
    }

    protected static String donor(long userId) {
        return TestTokens.token(userId, "DONOR");
    }

    // ---- the donation flow, step by step ----

    protected ResponseEntity<Map<String, Object>> startDonation(long campaignId, long amountMinor, String token) {
        return post("/api/v1/donations/orders", Map.of("campaignId", campaignId, "amountMinor", amountMinor), token);
    }

    /** Plays the donor paying on the provider's checkout: returns orderId, paymentId and signature. */
    protected Map<String, Object> pay(Object orderId, String token) {
        return post("/api/v1/donations/fake-checkout", Map.of("orderId", orderId), token).getBody();
    }

    protected ResponseEntity<Map<String, Object>> confirm(Map<String, Object> checkoutResult, String token) {
        return post("/api/v1/donations/confirm", checkoutResult, token);
    }

    /** Starts, pays and confirms a donation; returns the captured donation. */
    protected Map<String, Object> donate(long donorId, long campaignId, long amountMinor) {
        String token = donor(donorId);
        Object orderId = startDonation(campaignId, amountMinor, token).getBody().get("orderId");
        return confirm(pay(orderId, token), token).getBody();
    }

    // ---- notifications from the payment provider ----

    protected static String paymentNotification(String event, String paymentId, Object orderId, long amountMinor,
            String status) {
        return "{\"event\":\"" + event + "\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"" + paymentId
                + "\",\"order_id\":\"" + orderId + "\",\"amount\":" + amountMinor + ",\"currency\":\"INR\",\"status\":\""
                + status + "\",\"method\":\"upi\",\"fee\":236,\"tax\":36}}}}";
    }

    protected static String refundNotification(String paymentId, long amountMinor) {
        return "{\"event\":\"refund.processed\",\"payload\":{\"refund\":{\"entity\":{\"id\":\"rfnd_"
                + UUID.randomUUID() + "\",\"payment_id\":\"" + paymentId + "\",\"amount\":" + amountMinor + "}}}}";
    }

    /** Delivers a notification signed as the provider signs it. */
    protected ResponseEntity<Map<String, Object>> deliver(String body, String eventId) {
        return deliver(body, eventId, HmacSignatures.sign(body, SIGNING_SECRET));
    }

    protected ResponseEntity<Map<String, Object>> deliver(String body, String eventId, String signature) {
        RestClient.RequestBodySpec request = http.post().uri("/api/v1/webhooks/razorpay")
                .contentType(MediaType.APPLICATION_JSON);
        if (signature != null) {
            request.header("X-Razorpay-Signature", signature);
        }
        if (eventId != null) {
            request.header("X-Razorpay-Event-Id", eventId);
        }
        return request.body(body.getBytes(StandardCharsets.UTF_8)).retrieve().toEntity(JSON);
    }

    // ---- what was written and what was published ----

    protected String statusOf(Object donationId) {
        return jdbc.queryForObject("SELECT status FROM donations WHERE id = ?", String.class, donationId);
    }

    protected int outboxRowsFor(Object donationId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE payload LIKE ?", Integer.class,
                "%\"donationId\":" + donationId + ",%");
    }

    /** Events published to the broker for a donation, waiting until at least the expected number arrived. */
    protected List<DonationEvent> publishedFor(Object donationId, int atLeast) {
        long id = ((Number) donationId).longValue();
        Supplier<List<DonationEvent>> matching = () -> {
            drainObserverQueue();
            return PUBLISHED.stream().filter(event -> event.donationId() == id).toList();
        };
        await(() -> matching.get().size() >= atLeast, Duration.ofSeconds(20));
        return matching.get();
    }

    private void drainObserverQueue() {
        Message message;
        while ((message = rabbit.receive(ContainersConfig.OBSERVER_QUEUE)) != null) {
            PUBLISHED.add(json.readValue(message.getBody(), DonationEvent.class));
        }
    }

    protected static void await(Supplier<Boolean> condition, Duration atMost) {
        Instant deadline = Instant.now().plus(atMost);
        while (Instant.now().isBefore(deadline)) {
            if (condition.get()) {
                return;
            }
            pause(Duration.ofMillis(100));
        }
        if (!condition.get()) {
            throw new AssertionError("The expected state was not reached within " + atMost.toSeconds() + " seconds");
        }
    }

    protected static void pause(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // ---- plain HTTP helpers ----

    protected ResponseEntity<Map<String, Object>> post(String path, Object body, String token) {
        return post(path, body, token, Map.of());
    }

    protected ResponseEntity<Map<String, Object>> post(String path, Object body, String token, Map<String, String> headers) {
        RestClient.RequestBodySpec request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        new HashMap<>(headers).forEach(request::header);
        if (body != null) {
            request.body(body);
        }
        return authorized(request, token).retrieve().toEntity(JSON);
    }

    protected ResponseEntity<Map<String, Object>> get(String path, String token) {
        return authorized(http.get().uri(path), token).retrieve().toEntity(JSON);
    }

    /** Reads a list on success. On an error status the body is a problem document, so it is left unread. */
    protected ResponseEntity<List<Map<String, Object>>> getList(String path, String token) {
        return authorized(http.get().uri(path), token).exchange((request, response) -> {
            ResponseEntity.BodyBuilder answer = ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders());
            return response.getStatusCode().is2xxSuccessful() ? answer.body(response.bodyTo(JSON_LIST)) : answer.build();
        });
    }

    protected ResponseEntity<Map<String, Object>> put(String path, String token) {
        return authorized(http.put().uri(path), token).retrieve().toEntity(JSON);
    }

    protected ResponseEntity<Map<String, Object>> put(String path, Object body, String token) {
        return authorized(http.put().uri(path).contentType(MediaType.APPLICATION_JSON).body(body), token)
                .retrieve().toEntity(JSON);
    }

    private static RestClient.RequestHeadersSpec<?> authorized(RestClient.RequestHeadersSpec<?> request, String token) {
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }
}
