package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.files.MediaFiles;
import com.microlift.entity.User;
import com.microlift.support.IntegrationTestBase;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** Calls the running auth service over HTTP, the way the gateway does. */
class AuthApiIT extends IntegrationTestBase {

    @Value("${local.management.port}")
    private int managementPort;

    @Test
    void aNewDonorCanRegisterLogInAndReadTheirProfileWithoutThePasswordHash() {
        ResponseEntity<Map<String, Object>> registered = register("anita@example.com", "DONOR");
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(registered.getBody()).containsEntry("role", "DONOR").containsKeys("token", "expiresIn");

        ResponseEntity<Map<String, Object>> login = post("/api/v1/auth/login",
                Map.of("email", "anita@example.com", "password", PASSWORD), null);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String token = (String) login.getBody().get("token");

        ResponseEntity<Map<String, Object>> profile = get("/api/v1/auth/users/" + registered.getBody().get("id"), token);
        assertThat(profile.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(profile.getBody())
                .containsEntry("email", "anita@example.com")
                .containsEntry("verified", false)
                .doesNotContainKeys("password", "authorities", "username");
    }

    @Test
    void theAccessTokenIsRs256AndCarriesTheUserIdAndRolesButNoPersonalData() throws ParseException {
        Map<String, Object> registered = register("claims@example.com", "BENEFICIARY").getBody();

        SignedJWT jwt = SignedJWT.parse((String) registered.get("token"));
        JWTClaimsSet claims = jwt.getJWTClaimsSet();

        assertThat(jwt.getHeader().getAlgorithm().getName()).isEqualTo("RS256");
        assertThat(jwt.getHeader().getKeyID()).isNotBlank();
        assertThat(claims.getIssuer()).isEqualTo("microlift-auth");
        assertThat(claims.getSubject()).isEqualTo(String.valueOf(registered.get("id")));
        assertThat(claims.getStringListClaim("roles")).containsExactly("BENEFICIARY");
        assertThat(claims.getJWTID()).isNotBlank();
        assertThat(claims.getExpirationTime()).isAfter(claims.getIssueTime());
        assertThat(claims.toString()).doesNotContain("claims@example.com");
    }

    @Test
    void thePublicKeyIsPublishedWithoutItsPrivatePart() {
        ResponseEntity<Map<String, Object>> jwks = get("/.well-known/jwks.json", null);

        assertThat(jwks.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> keys = (List<Map<String, Object>>) jwks.getBody().get("keys");
        assertThat(keys).singleElement().satisfies(key -> assertThat(key)
                .containsEntry("kty", "RSA")
                .containsKeys("kid", "n", "e")
                .doesNotContainKeys("d", "p", "q", "dp", "dq", "qi"));
    }

    @Test
    void invalidRegistrationIsRejectedFieldByField() {
        ResponseEntity<Map<String, Object>> response = post("/api/v1/auth/register",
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
        register("once@example.com", "DONOR");

        assertThat(register("once@example.com", "DONOR").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void registrationCannotCreateAnAdministrator() {
        assertThat(register("mallory@example.com", "ADMIN").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(users.existsByEmail("mallory@example.com")).isFalse();
    }

    @Test
    void aWrongPasswordAndAnUnknownEmailGetTheSameAnswer() {
        register("bob@example.com", "DONOR");

        ResponseEntity<Map<String, Object>> wrongPassword = post("/api/v1/auth/login",
                Map.of("email", "bob@example.com", "password", "not-the-password"), null);
        ResponseEntity<Map<String, Object>> unknownEmail = post("/api/v1/auth/login",
                Map.of("email", "nobody@example.com", "password", PASSWORD), null);

        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail.getBody()).isEqualTo(wrongPassword.getBody());
    }

    @Test
    void anAdministratorCanVerifyABeneficiaryAndSeesThemListed() {
        User beneficiary = withKycDocument(user(User.Role.BENEFICIARY));
        String adminToken = tokenFor(user(User.Role.ADMIN));

        assertThat(post("/api/v1/auth/verify-user/" + beneficiary.getId() + "?status=NOT-A-STATUS", null, adminToken)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/auth/verify-user/" + beneficiary.getId() + "?status=VERIFIED", null, adminToken)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(getList("/api/v1/admin/beneficiaries", adminToken).getBody())
                .filteredOn(listed -> beneficiary.getEmail().equals(listed.get("email")))
                .singleElement()
                .satisfies(listed -> assertThat(listed)
                        .containsEntry("kycStatus", "VERIFIED")
                        .containsEntry("verified", true)
                        .doesNotContainKey("password"));
    }

    @Test
    void anAccountThatSubmittedNoDocumentCannotBeVerified() {
        User beneficiary = user(User.Role.BENEFICIARY);
        String adminToken = tokenFor(user(User.Role.ADMIN));

        ResponseEntity<Map<String, Object>> refused =
                post("/api/v1/auth/verify-user/" + beneficiary.getId() + "?status=VERIFIED", null, adminToken);

        assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(get("/api/v1/auth/users/" + beneficiary.getId(), adminToken).getBody()).containsEntry("verified", false);
        // Rejecting needs no document.
        assertThat(post("/api/v1/auth/verify-user/" + beneficiary.getId() + "?status=REJECTED", null, adminToken)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void uploadingANewKycDocumentPutsTheUserBackToPending() {
        User beneficiary = withKycDocument(user(User.Role.BENEFICIARY));
        String adminToken = tokenFor(user(User.Role.ADMIN));
        post("/api/v1/auth/verify-user/" + beneficiary.getId() + "?status=VERIFIED", null, adminToken);
        String newDocument = kycDocumentOf(beneficiary);
        String fileId = newDocument.substring(newDocument.lastIndexOf('/') + 1);
        String token = tokenFor(beneficiary);

        // The client names the file by whatever address it knows it under.
        ResponseEntity<Map<String, Object>> updated = post("/api/v1/auth/update-kyc",
                Map.of("email", beneficiary.getEmail(), "kycUrl", "http://localhost:8080/api/v1/media/documents/" + fileId),
                token);

        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get("/api/v1/auth/users/" + beneficiary.getId(), adminToken).getBody())
                .containsEntry("kycStatus", "PENDING")
                .containsEntry("verified", false)
                .containsEntry("kycDocumentUrl", newDocument);
        // The media service was asked with the beneficiary's own token.
        assertThat(MEDIA_SERVICE.calls()).singleElement()
                .satisfies(call -> assertThat(call.authorization()).isEqualTo("Bearer " + token));
    }

    @Test
    void aKycDocumentMustBeTheAccountsOwnFinishedPrivateUpload() {
        User beneficiary = user(User.Role.BENEFICIARY);
        User someoneElse = user(User.Role.BENEFICIARY);
        String token = tokenFor(beneficiary);

        for (String refused : List.of(
                "http://localhost/files/id.pdf",
                "https://evil.example/tracker.png",
                MEDIA_SERVICE.missingFile(),
                kycDocumentOf(someoneElse),
                MEDIA_SERVICE.file(MediaFiles.CAMPAIGN_IMAGE, beneficiary.getId()),
                MEDIA_SERVICE.file(MediaFiles.CAMPAIGN_DOCUMENT, beneficiary.getId()),
                MEDIA_SERVICE.unfinishedFile(MediaFiles.KYC_DOCUMENT, beneficiary.getId()))) {
            assertThat(post("/api/v1/auth/update-kyc", Map.of("email", beneficiary.getEmail(), "kycUrl", refused), token)
                    .getStatusCode()).as(refused).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        assertThat(users.findById(beneficiary.getId()).orElseThrow().getKycDocumentUrl()).isNull();
    }

    @Test
    void whenTheMediaServiceIsDownNoDocumentIsRecorded() {
        User beneficiary = user(User.Role.BENEFICIARY);
        String document = kycDocumentOf(beneficiary);
        MEDIA_SERVICE.unavailable(true);

        ResponseEntity<Map<String, Object>> answer = post("/api/v1/auth/update-kyc",
                Map.of("email", beneficiary.getEmail(), "kycUrl", document), tokenFor(beneficiary));

        assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(users.findById(beneficiary.getId()).orElseThrow().getKycDocumentUrl()).isNull();
    }

    @Test
    void aMissingUserIsNotFound() {
        ResponseEntity<Map<String, Object>> response = get("/api/v1/auth/users/999999", tokenFor(user(User.Role.DONOR)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("detail", "User not found");
    }

    @Test
    void healthAndApiDocumentationArePublic() {
        assertThat(get("/readyz", null).getBody()).containsEntry("status", "UP");
        assertThat(get("/livez", null).getBody()).containsEntry("status", "UP");

        ResponseEntity<Map<String, Object>> docs = get("/v3/api-docs", null);
        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) docs.getBody().get("paths");
        assertThat(paths).containsKeys("/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/admin/beneficiaries")
                .doesNotContainKey("/.well-known/jwks.json");
    }

    @Test
    void metricsAndTheFullHealthReportAnswerOnlyOnTheManagementPort() {
        assertThat(get("/actuator/prometheus", null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get("/actuator/health", null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        RestClient management = RestClient.create("http://localhost:" + managementPort);
        assertThat(management.get().uri("/actuator/prometheus").retrieve().body(String.class))
                .contains("application=\"auth-service\"")
                .contains("http_server_requests_seconds_bucket");
        assertThat(management.get().uri("/actuator/health/readiness").retrieve().body(String.class)).contains("UP");
    }

    private ResponseEntity<Map<String, Object>> register(String email, String role) {
        return post("/api/v1/auth/register",
                Map.of("fullName", "Test Person", "email", email, "password", PASSWORD, "role", role), null);
    }
}
