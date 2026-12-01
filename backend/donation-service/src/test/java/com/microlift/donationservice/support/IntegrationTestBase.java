package com.microlift.donationservice.support;

import com.microlift.common.security.TestJwtDecoderConfig;
import com.microlift.common.security.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

/**
 * Starts the whole service on a random port against an empty MySQL 8.4 container, trusting
 * tokens from {@link TestTokens}, with the campaign service replaced by
 * {@link CampaignServiceStub}. Every subclass shares one application and one database, so
 * tests must use their own data.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({MySqlContainerConfig.class, TestJwtDecoderConfig.class})
public abstract class IntegrationTestBase {

    protected static final CampaignServiceStub CAMPAIGN_SERVICE = CampaignServiceStub.start();

    protected static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    protected static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_LIST =
            new ParameterizedTypeReference<>() {
            };

    /** An administrator token, for setting up data. */
    protected static final String ADMIN = TestTokens.token(1, "ADMIN");

    private static final AtomicLong IDS = new AtomicLong(1000);

    @DynamicPropertySource
    static void campaignServiceAddress(DynamicPropertyRegistry registry) {
        registry.add("microlift.services.campaign.url", CAMPAIGN_SERVICE::baseUrl);
    }

    @Value("${local.server.port}")
    protected int port;

    protected RestClient http;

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

    protected static Map<String, Object> donation(long donorId, long campaignId, int amount, boolean anonymous,
            String paymentId) {
        return Map.of("amount", amount, "campaignId", campaignId, "donorId", donorId, "isAnonymous", anonymous,
                "paymentId", paymentId);
    }

    protected ResponseEntity<Map<String, Object>> post(String path, Object body, String token) {
        RestClient.RequestBodySpec request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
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
            return response.getStatusCode().is2xxSuccessful()
                    ? answer.body(response.bodyTo(new ParameterizedTypeReference<List<Map<String, Object>>>() {
                    }))
                    : answer.build();
        });
    }

    protected ResponseEntity<Map<String, Object>> put(String path, String token) {
        return authorized(http.put().uri(path), token).retrieve().toEntity(JSON);
    }

    private static RestClient.RequestHeadersSpec<?> authorized(RestClient.RequestHeadersSpec<?> request, String token) {
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }
}
