package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.entity.User;
import com.microlift.support.IntegrationTestBase;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Calls the running auth service over HTTP, the way the gateway does. */
class AuthApiIT extends IntegrationTestBase {

    @Test
    void aNewDonorCanRegisterLogInAndReadTheirProfileWithoutThePasswordHash() {
        ResponseEntity<Map<String, Object>> registered = register("anita@example.com", "DONOR");
        assertThat(registered.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(registered.getBody()).containsEntry("role", "DONOR").containsKeys("token", "expiresIn");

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

        ResponseEntity<Map<String, Object>> wrongPassword = post("/api/auth/login",
                Map.of("email", "bob@example.com", "password", "not-the-password"), null);
        ResponseEntity<Map<String, Object>> unknownEmail = post("/api/auth/login",
                Map.of("email", "nobody@example.com", "password", PASSWORD), null);

        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail.getBody()).isEqualTo(wrongPassword.getBody());
    }

    @Test
    void anAdministratorCanVerifyABeneficiaryAndSeesThemListed() {
        User beneficiary = user(User.Role.BENEFICIARY);
        String adminToken = tokenFor(user(User.Role.ADMIN));

        assertThat(post("/api/auth/verify-user/" + beneficiary.getId() + "?status=NOT-A-STATUS", null, adminToken)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/auth/verify-user/" + beneficiary.getId() + "?status=VERIFIED", null, adminToken)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(getList("/api/admin/beneficiaries", adminToken).getBody())
                .filteredOn(listed -> beneficiary.getEmail().equals(listed.get("email")))
                .singleElement()
                .satisfies(listed -> assertThat(listed)
                        .containsEntry("kycStatus", "VERIFIED")
                        .containsEntry("verified", true)
                        .doesNotContainKey("password"));
    }

    @Test
    void uploadingANewKycDocumentPutsTheUserBackToPending() {
        User beneficiary = user(User.Role.BENEFICIARY);
        String adminToken = tokenFor(user(User.Role.ADMIN));
        post("/api/auth/verify-user/" + beneficiary.getId() + "?status=VERIFIED", null, adminToken);

        ResponseEntity<Map<String, Object>> updated = post("/api/auth/update-kyc",
                Map.of("email", beneficiary.getEmail(), "kycUrl", "http://localhost/files/new-id.pdf"),
                tokenFor(beneficiary));

        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(get("/api/auth/users/" + beneficiary.getId(), adminToken).getBody())
                .containsEntry("kycStatus", "PENDING")
                .containsEntry("verified", false)
                .containsEntry("kycDocumentUrl", "http://localhost/files/new-id.pdf");
    }

    @Test
    void aMissingUserIsNotFound() {
        ResponseEntity<Map<String, Object>> response = get("/api/auth/users/999999", tokenFor(user(User.Role.DONOR)));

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
        assertThat(paths).containsKeys("/api/auth/login", "/api/auth/register", "/api/admin/beneficiaries")
                .doesNotContainKey("/.well-known/jwks.json");
    }

    private ResponseEntity<Map<String, Object>> register(String email, String role) {
        return post("/api/auth/register",
                Map.of("fullName", "Test Person", "email", email, "password", PASSWORD, "role", role), null);
    }
}
