package com.microlift.campaignservice.support;

import com.microlift.common.files.MediaFiles;
import com.microlift.common.files.MediaServiceStub;
import com.microlift.common.security.TestJwtDecoderConfig;
import com.microlift.common.security.TestTokens;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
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
 * Starts the whole service on a random port against an empty MySQL 8.4 and a RabbitMQ
 * container and makes it trust tokens from {@link TestTokens}. Every subclass shares one
 * application, one database and one broker, so tests must use their own data. The media
 * service, which is asked about every picture and document, is replaced by
 * {@link MediaServiceStub}; the auth service, asked whether a beneficiary's identity is checked
 * before a campaign goes live, by {@link AuthServiceStub}.
 *
 * <p>Message retries are shortened so a test of a failing message takes a second, not ten.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.rabbitmq.listener.simple.retry.initial-interval=50ms",
    "spring.rabbitmq.listener.simple.retry.max-attempts=3"})
@Import({MySqlContainerConfig.class, TestJwtDecoderConfig.class})
public abstract class IntegrationTestBase {

    protected static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    protected static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_LIST =
            new ParameterizedTypeReference<>() {
            };

    /** An administrator token, for setting up data. */
    protected static final String ADMIN = TestTokens.token(1, "ADMIN");

    protected static final MediaServiceStub MEDIA_SERVICE = MediaServiceStub.start();
    protected static final AuthServiceStub AUTH_SERVICE = AuthServiceStub.start();

    private static final AtomicLong USER_IDS = new AtomicLong(1000);

    @DynamicPropertySource
    static void serviceAddresses(DynamicPropertyRegistry registry) {
        registry.add("microlift.services.media.url", MEDIA_SERVICE::url);
        registry.add("microlift.services.auth.url", AUTH_SERVICE::url);
    }

    @Value("${local.server.port}")
    protected int port;

    protected RestClient http;

    @BeforeEach
    void otherServicesAnswer() {
        MEDIA_SERVICE.reset();
        AUTH_SERVICE.reset();
    }

    @BeforeEach
    void client() {
        // Error statuses are returned, not thrown, so tests can assert on them.
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    /** A user ID no other test uses. */
    protected static long newUserId() {
        return USER_IDS.incrementAndGet();
    }

    /** The address of a finished document this user uploaded to the media service. */
    protected static String documentOf(long userId) {
        return MEDIA_SERVICE.file(MediaFiles.CAMPAIGN_DOCUMENT, userId);
    }

    /** The address of a finished campaign picture this user uploaded to the media service. */
    protected static String pictureOf(long userId) {
        return MEDIA_SERVICE.file(MediaFiles.CAMPAIGN_IMAGE, userId);
    }

    protected static String beneficiary(long userId) {
        return TestTokens.token(userId, "BENEFICIARY");
    }

    protected static Map<String, Object> validCampaign(String title, long beneficiaryId) {
        Map<String, Object> request = new HashMap<>();
        request.put("title", title);
        request.put("description", "Created by an integration test.");
        request.put("category", "EDUCATION");
        request.put("goalAmountMinor", 4_000_000);
        request.put("location", "Pune");
        request.put("endDate", LocalDate.now().plusDays(30).toString());
        request.put("beneficiaryId", beneficiaryId);
        return request;
    }

    /** Creates a campaign as its beneficiary and returns its ID. */
    protected Object createCampaign(String title, long beneficiaryId) {
        return post("/api/v1/campaigns", validCampaign(title, beneficiaryId), beneficiary(beneficiaryId)).getBody().get("id");
    }

    protected Object createActiveCampaign(String title, long beneficiaryId) {
        Object id = createCampaign(title, beneficiaryId);
        post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN);
        return id;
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

    protected ResponseEntity<Map<String, Object>> delete(String path, String token) {
        return authorized(http.delete().uri(path), token).retrieve().toEntity(JSON);
    }

    protected List<Object> idsIn(String path, String token) {
        return getList(path, token).getBody().stream().map(campaign -> campaign.get("id")).toList();
    }

    /** Every entry of a paged list (a path without query parameters, or with some), page by page. */
    @SuppressWarnings("unchecked")
    protected List<Map<String, Object>> allPages(String path, String token) {
        List<Map<String, Object>> entries = new ArrayList<>();
        String separator = path.contains("?") ? "&" : "?";
        for (int page = 0; ; page++) {
            Map<String, Object> body = get(path + separator + "size=100&page=" + page, token).getBody();
            entries.addAll((List<Map<String, Object>>) body.get("items"));
            if (page + 1 >= ((Number) body.get("totalPages")).intValue()) {
                return entries;
            }
        }
    }

    protected List<Object> idsOnAllPages(String path, String token) {
        return allPages(path, token).stream().map(campaign -> campaign.get("id")).toList();
    }

    protected static RestClient.RequestHeadersSpec<?> authorized(RestClient.RequestHeadersSpec<?> request, String token) {
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }
}
