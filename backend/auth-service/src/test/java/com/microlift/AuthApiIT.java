package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.client.RestClient;

/** Calls the running auth service over HTTP, the way the gateway does. */
@IntegrationTest
class AuthApiIT {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    private static final String PASSWORD = "Correct-horse-9";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private RestClient http;

    @BeforeEach
    void client() {
        // Error statuses are returned, not thrown, so tests can assert on them.
        http = RestClient.builder().baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { })
                .build();
    }

    @Test
    void aNewDonorCanRegisterLogInAndReadTheirProfileWithoutThePasswordHash() {
        ResponseEntity<Map<String, Object>> registered = register("anita@example.com", PASSWORD, "DONOR");
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(registered.getBody()).containsEntry("role", "DONOR").containsKey("token");

        ResponseEntity<Map<String, Object>> login = post("/api/auth/login",
                Map.of("email", "anita@example.com", "password", PASSWORD), null);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String token = (String) login.getBody().get("token");

        ResponseEntity<Map<String, Object>> profile = get("/api/auth/users/" + registered.getBody().get("id"), token);
        assertThat(profile.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(profile.getBody())
                .containsEntry("email", "anita@example.com")
                .containsEntry("username", "anita@example.com")
                .containsEntry("verified", false)
                .doesNotContainKeys("password", "authorities");
    }

    @Test
    void invalidRegistrationIsRejectedFieldByField() {
        ResponseEntity<Map<String, Object>> response = post("/api/auth/register",
                Map.of("fullName", "", "email", "not-an-email", "password", "short"), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> errors = (List<Map<String, String>>) response.getBody().get("errors");
        assertThat(errors).extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("fullName", "email", "password");
    }

    @Test
    void anEmailCanOnlyBeRegisteredOnce() {
        register("once@example.com", PASSWORD, "DONOR");

        assertThat(register("once@example.com", PASSWORD, "DONOR").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void registrationCannotCreateAnAdministrator() {
        assertThat(register("mallory@example.com", PASSWORD, "ADMIN").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(users.existsByEmail("mallory@example.com")).isFalse();
    }

    @Test
    void aWrongPasswordIsUnauthorized() {
        register("bob@example.com", PASSWORD, "DONOR");

        ResponseEntity<Map<String, Object>> response = post("/api/auth/login",
                Map.of("email", "bob@example.com", "password", "not-the-password"), null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void protectedEndpointsNeedATokenAndTheRightRole() {
        String donorToken = (String) register("carol@example.com", PASSWORD, "DONOR").getBody().get("token");
        String adminToken = adminToken("root-it@example.com");

        assertThat(get("/api/admin/beneficiaries", null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/admin/beneficiaries", "not-a-token").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get("/api/admin/beneficiaries", donorToken).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(getList("/api/admin/beneficiaries", adminToken).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void anAdministratorCanVerifyABeneficiaryAndSeesThemListed() {
        Object beneficiaryId = register("dev@example.com", PASSWORD, "BENEFICIARY").getBody().get("id");
        String adminToken = adminToken("verifier-it@example.com");

        assertThat(post("/api/auth/verify-user/" + beneficiaryId + "?status=NOT-A-STATUS", null, adminToken)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/auth/verify-user/" + beneficiaryId + "?status=VERIFIED", null, adminToken)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<List<Map<String, Object>>> listed = getList("/api/admin/beneficiaries", adminToken);
        assertThat(listed.getBody())
                .filteredOn(user -> "dev@example.com".equals(user.get("email")))
                .singleElement()
                .satisfies(user -> assertThat(user)
                        .containsEntry("kycStatus", "VERIFIED")
                        .containsEntry("verified", true)
                        .doesNotContainKey("password"));
    }

    @Test
    void aMissingUserIsNotFound() {
        String token = (String) register("erin@example.com", PASSWORD, "DONOR").getBody().get("token");

        ResponseEntity<Map<String, Object>> response = get("/api/auth/users/999999", token);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("detail", "User not found");
    }

    @Test
    void healthAndApiDocumentationArePublic() {
        assertThat(get("/actuator/health/readiness", null).getBody()).containsEntry("status", "UP");

        ResponseEntity<Map<String, Object>> docs = get("/v3/api-docs", null);
        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) docs.getBody().get("paths");
        assertThat(paths).containsKeys("/api/auth/login", "/api/auth/register", "/api/admin/beneficiaries");
    }

    private ResponseEntity<Map<String, Object>> register(String email, String password, String role) {
        return post("/api/auth/register",
                Map.of("fullName", "Test Person", "email", email, "password", password, "role", role), null);
    }

    /** Administrators cannot register, so the test stores one directly and logs in. */
    private String adminToken(String email) {
        User admin = new User();
        admin.setEmail(email);
        admin.setFullName("Test Administrator");
        admin.setPassword(passwordEncoder.encode(PASSWORD));
        admin.setRole(User.Role.ADMIN);
        users.save(admin);
        return (String) post("/api/auth/login", Map.of("email", email, "password", PASSWORD), null)
                .getBody().get("token");
    }

    private ResponseEntity<Map<String, Object>> post(String path, Object body, String token) {
        RestClient.RequestBodySpec request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.body(body);
        }
        return request.retrieve().toEntity(JSON);
    }

    private ResponseEntity<Map<String, Object>> get(String path, String token) {
        return authorized(path, token).retrieve().toEntity(JSON);
    }

    private ResponseEntity<List<Map<String, Object>>> getList(String path, String token) {
        return authorized(path, token).retrieve().toEntity(new ParameterizedTypeReference<>() {
        });
    }

    private RestClient.RequestHeadersSpec<?> authorized(String path, String token) {
        RestClient.RequestHeadersSpec<?> request = http.get().uri(path);
        return token == null ? request : request.header("Authorization", "Bearer " + token);
    }
}
