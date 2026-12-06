package com.microlift.support;

import com.microlift.common.files.MediaFiles;
import com.microlift.common.files.MediaServiceStub;
import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.security.JwtKeys;
import com.microlift.security.TokenService;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

/**
 * Starts the whole service on a random port against an empty MySQL 8.4 container, with a
 * token signing key generated for this test run. Every subclass shares one application and
 * one database, so tests must use their own data. The media service, which the auth
 * service asks about KYC documents, is replaced by {@link MediaServiceStub}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(MySqlContainerConfig.class)
public abstract class IntegrationTestBase {

    protected static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    protected static final String PASSWORD = "Correct-horse-9";

    protected static final MediaServiceStub MEDIA_SERVICE = MediaServiceStub.start();

    private static final String SIGNING_KEY = JwtKeys.generate().toBase64Pkcs8();
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry registry) {
        registry.add("microlift.security.jwt.private-key", () -> SIGNING_KEY);
        registry.add("microlift.services.media.url", MEDIA_SERVICE::url);
    }

    @Value("${local.server.port}")
    protected int port;

    @Autowired
    protected UserRepository users;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected TokenService tokens;

    protected RestClient http;

    @BeforeEach
    void mediaServiceAnswers() {
        MEDIA_SERVICE.reset();
    }

    @BeforeEach
    void client() {
        // Error statuses are returned, not thrown, so tests can assert on them.
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    /** Stores a user with a unique email and the shared test password. */
    protected User user(User.Role role) {
        User user = new User();
        user.setEmail(role.name().toLowerCase() + SEQUENCE.incrementAndGet() + "@it.example.com");
        user.setFullName("Test " + role.name().charAt(0) + role.name().substring(1).toLowerCase());
        user.setPassword(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        return users.save(user);
    }

    /** The address of a finished KYC document this user uploaded to the media service. */
    protected static String kycDocumentOf(User user) {
        return MEDIA_SERVICE.file(MediaFiles.KYC_DOCUMENT, user.getId());
    }

    /** Puts a KYC document on record for the user, as if they had submitted it. */
    protected User withKycDocument(User user) {
        user.setKycDocumentUrl(kycDocumentOf(user));
        user.setKycStatus("PENDING");
        return users.save(user);
    }

    protected String tokenFor(User user) {
        return tokens.issue(user).value();
    }

    protected ResponseEntity<Map<String, Object>> post(String path, Object body, String token) {
        RestClient.RequestBodySpec request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.body(body);
        }
        return request.retrieve().toEntity(JSON);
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

    protected ResponseEntity<Map<String, Object>> delete(String path, String token) {
        return authorized(http.delete().uri(path), token).retrieve().toEntity(JSON);
    }

    private static RestClient.RequestHeadersSpec<?> authorized(RestClient.RequestHeadersSpec<?> request, String token) {
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }
}
