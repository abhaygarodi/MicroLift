package com.microlift.mediaservice.support;

import com.microlift.common.security.TestJwtDecoderConfig;
import com.microlift.common.security.TestTokens;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Starts the whole media service on a random port against real MySQL and a real object
 * store, trusting tokens from {@link TestTokens}. Every subclass shares one application,
 * so tests use their own users and files.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "microlift.media.public-base-url=https://api.microlift.example",
    // Short, so that a test can watch a link to a private document stop working.
    "microlift.media.document-link-ttl=3s",
    // Housekeeping is run by the test that is about it, not by the clock.
    "microlift.media.cleanup-interval-ms=86400000"})
@Import({ContainersConfig.class, TestJwtDecoderConfig.class})
public abstract class IntegrationTestBase {

    protected static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    protected static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_LIST =
            new ParameterizedTypeReference<>() {
            };
    protected static final String ADMIN = TestTokens.token(1, "ADMIN");
    protected static final String PNG = "image/png";
    protected static final String PDF = "application/pdf";

    private static final AtomicLong IDS = new AtomicLong(1000);
    /** Redirects are returned, not followed, so tests can see where a public file is served from. */
    private static final HttpClient PLAIN = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @Value("${local.server.port}")
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    protected RestClient http;

    @BeforeEach
    void client() {
        // Error statuses are returned, not thrown, so tests can assert on them.
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .requestFactory(new JdkClientHttpRequestFactory(PLAIN))
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    protected static long newUserId() {
        return IDS.incrementAndGet();
    }

    protected static String user(long userId) {
        return TestTokens.token(userId, "BENEFICIARY");
    }

    // ---- file contents ----

    /** Bytes that start the way a PNG does, of the given total size. */
    protected static byte[] png(int size) {
        byte[] bytes = filled(size, (byte) 7);
        byte[] signature = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(signature, 0, bytes, 0, signature.length);
        return bytes;
    }

    /** Bytes that start the way a PDF does, of the given total size. */
    protected static byte[] pdf(int size) {
        byte[] bytes = filled(size, (byte) ' ');
        byte[] header = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, bytes, 0, header.length);
        return bytes;
    }

    private static byte[] filled(int size, byte with) {
        byte[] bytes = new byte[size];
        Arrays.fill(bytes, with);
        return bytes;
    }

    // ---- the three steps of an upload ----

    protected ResponseEntity<Map<String, Object>> announce(String purpose, String contentType, long sizeBytes, String token) {
        return post("/api/v1/media/uploads", Map.of("purpose", purpose, "contentType", contentType, "sizeBytes", sizeBytes),
                token);
    }

    /** Sends bytes to an upload link the way a browser would; returns the store's status code. */
    protected static int send(Map<String, Object> ticket, byte[] content, String contentType) {
        HttpRequest request = HttpRequest.newBuilder(URI.create((String) ticket.get("uploadUrl")))
                .header("Content-Type", contentType)
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content)).build();
        return exchange(request).statusCode();
    }

    protected ResponseEntity<Map<String, Object>> complete(Object fileId, String token) {
        return post("/api/v1/media/uploads/" + fileId + "/complete", null, token);
    }

    /** Announces, sends and completes; returns the stored file as the service describes it. */
    protected Map<String, Object> uploaded(String purpose, String contentType, byte[] content, String token) {
        Map<String, Object> ticket = announce(purpose, contentType, content.length, token).getBody();
        int sent = send(ticket, content, contentType);
        if (sent != 200) {
            throw new AssertionError("The object store refused the upload with status " + sent);
        }
        return complete(ticket.get("fileId"), token).getBody();
    }

    // ---- plain HTTP ----

    /** A GET that goes anywhere (the service or the object store), without a token and without following redirects. */
    protected static HttpResponse<byte[]> fetch(String url) {
        return exchange(HttpRequest.newBuilder(URI.create(url)).GET().build());
    }

    private static HttpResponse<byte[]> exchange(HttpRequest request) {
        try {
            return PLAIN.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    protected String address(String path) {
        return "http://localhost:" + port + path;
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
            return response.getStatusCode().is2xxSuccessful() ? answer.body(response.bodyTo(JSON_LIST)) : answer.build();
        });
    }

    /** The one-request upload that was removed; used to check that it stays gone. */
    protected ResponseEntity<Map<String, Object>> uploadInOneRequest(byte[] content, String fileName, String purpose,
            String token) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return fileName;
            }
        });
        if (purpose != null) {
            form.add("purpose", purpose);
        }
        RestClient.RequestBodySpec request = http.post().uri("/api/v1/media/upload").contentType(MediaType.MULTIPART_FORM_DATA);
        return authorized(request.body(form), token).retrieve().toEntity(JSON);
    }

    private static RestClient.RequestHeadersSpec<?> authorized(RestClient.RequestHeadersSpec<?> request, String token) {
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }
}
