package com.microlift.mediaservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.TestJwtDecoderConfig;
import com.microlift.common.security.TestTokens;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** Calls the running media service over HTTP: uploading needs a token, fetching does not. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "microlift.media.upload-dir=target/it-uploads",
    "microlift.media.public-base-url=https://files.example.com"})
@Import(TestJwtDecoderConfig.class)
class MediaAccessIT {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};

    @Value("${local.server.port}")
    private int port;

    private RestClient http;

    @BeforeEach
    void client() {
        // Error statuses are returned, not thrown, so tests can assert on them.
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    @Test
    void uploadingNeedsAValidToken() {
        assertThat(upload("photo.png", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        for (String bad : List.of(TestTokens.expiredToken(5, "DONOR"), TestTokens.forgedToken(5, "DONOR"),
                TestTokens.tokenFromAnotherIssuer(5, "DONOR"), "not-a-token")) {
            assertThat(upload("photo.png", bad).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void anySignedInUserCanUploadAndAnyoneCanThenFetchTheFile() {
        ResponseEntity<Map<String, Object>> uploaded = upload("photo.png", TestTokens.token(5, "BENEFICIARY"));

        assertThat(uploaded.getStatusCode()).isEqualTo(HttpStatus.OK);
        String url = (String) uploaded.getBody().get("url");
        assertThat(url).startsWith("https://files.example.com/api/media/files/").endsWith(".png");

        ResponseEntity<byte[]> fetched = http.get().uri("/api/media/files/" + url.substring(url.lastIndexOf('/') + 1))
                .retrieve().toEntity(byte[].class);
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fetched.getBody()).isEqualTo(PNG);
        assertThat(fetched.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(fetched.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void aFileTypeOutsideTheAllowListIsABadRequest() {
        ResponseEntity<Map<String, Object>> response = upload("tool.exe", TestTokens.token(5, "DONOR"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void aMissingFileIsNotFoundForEveryone() {
        ResponseEntity<Map<String, Object>> response = http.get().uri("/api/media/files/nothing-here.png")
                .retrieve().toEntity(JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("detail", "File not found");
    }

    private ResponseEntity<Map<String, Object>> upload(String fileName, String token) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(PNG) {
            @Override
            public String getFilename() {
                return fileName;
            }
        });
        RestClient.RequestBodySpec request = http.post().uri("/api/media/upload").contentType(MediaType.MULTIPART_FORM_DATA);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request.body(form).retrieve().toEntity(JSON);
    }
}
