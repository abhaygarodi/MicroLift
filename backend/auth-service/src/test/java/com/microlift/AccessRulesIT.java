package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.TestTokens;
import com.microlift.entity.User;
import com.microlift.support.IntegrationTestBase;
import java.util.LinkedHashMap;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Who may call what in the auth service. Each endpoint is called as nobody, as a donor, as
 * the beneficiary the request is about, as a different beneficiary and as an administrator.
 */
class AccessRulesIT extends IntegrationTestBase {

    private User owner;
    private User otherBeneficiary;
    private Map<String, String> callers;

    @BeforeEach
    void people() {
        owner = user(User.Role.BENEFICIARY);
        otherBeneficiary = user(User.Role.BENEFICIARY);
        callers = new LinkedHashMap<>();
        callers.put("anonymous", null);
        callers.put("donor", tokenFor(user(User.Role.DONOR)));
        callers.put("owner", tokenFor(owner));
        callers.put("other", tokenFor(otherBeneficiary));
        callers.put("admin", tokenFor(user(User.Role.ADMIN)));
    }

    @Test
    void everyEndpointAnswersEachKindOfCallerAsDesigned() {
        SoftAssertions rules = new SoftAssertions();
        Map<String, Object> kyc = Map.of("email", owner.getEmail(), "kycUrl", kycDocumentOf(owner));

        //                                                        anonymous donor owner other admin
        expect(rules, "GET  /api/v1/admin/beneficiaries", c -> getList("/api/v1/admin/beneficiaries", c), 401, 403, 403, 403, 200);
        expect(rules, "POST /api/v1/auth/verify-user/{id}",
                c -> post("/api/v1/auth/verify-user/" + owner.getId() + "?status=PENDING", null, c), 401, 403, 403, 403, 200);
        // Asked by the campaign service with the approving administrator's token.
        expect(rules, "GET  /internal/users/{id}/identity",
                c -> get("/internal/users/" + owner.getId() + "/identity", c), 401, 403, 403, 403, 200);
        // Documents are no longer stored or served here; they are opened through the media service.
        expect(rules, "GET  /api/v1/auth/kyc-files/{name} (removed)",
                c -> get("/api/v1/auth/kyc-files/none.pdf", c), 401, 404, 404, 404, 404);
        expect(rules, "GET  /api/v1/auth/users/{id}",
                c -> get("/api/v1/auth/users/" + owner.getId(), c), 401, 200, 200, 200, 200);
        expect(rules, "POST /api/v1/auth/update-kyc",
                c -> post("/api/v1/auth/update-kyc", kyc, c), 401, 403, 200, 403, 200);
        expect(rules, "GET  /api/v1/admin/audit", c -> get("/api/v1/admin/audit", c), 401, 403, 403, 403, 200);
        expect(rules, "GET  /api/v1/admin/administrators",
                c -> getList("/api/v1/admin/administrators", c), 401, 403, 403, 403, 200);
        expect(rules, "POST /api/v1/admin/administrators",
                c -> post("/api/v1/admin/administrators",
                        Map.of("fullName", "Second Admin", "email", "second-admin@it.example.com"), c),
                401, 403, 403, 403, 201);
        expect(rules, "POST /api/v1/auth/resend-verification",
                c -> post("/api/v1/auth/resend-verification", null, c), 401, 202, 202, 202, 202);
        expect(rules, "POST /api/v1/auth/logout", c -> post("/api/v1/auth/logout", null, c), 401, 200, 200, 200, 200);
        // Last of the rows about people: it removes the "other" beneficiary.
        expect(rules, "DELETE /api/v1/admin/users/{id}",
                c -> delete("/api/v1/admin/users/" + otherBeneficiary.getId(), c), 401, 403, 403, 403, 200);
        expect(rules, "GET  /api/anything-else", c -> get("/api/not-a-real-endpoint", c), 401, 404, 404, 404, 404);

        rules.assertAll();
    }

    @Test
    void anotherUsersProfileShowsTheirNameOnly() {
        Map<String, Object> seenByOther = get("/api/v1/auth/users/" + owner.getId(), callers.get("other")).getBody();
        Map<String, Object> seenByOwner = get("/api/v1/auth/users/" + owner.getId(), callers.get("owner")).getBody();
        Map<String, Object> seenByAdmin = get("/api/v1/auth/users/" + owner.getId(), callers.get("admin")).getBody();

        assertThat(seenByOther).containsEntry("fullName", owner.getFullName());
        assertThat(seenByOther.get("email")).isNull();
        assertThat(seenByOther.get("phoneNumber")).isNull();
        assertThat(seenByOther.get("kycStatus")).isNull();
        assertThat(seenByOther.get("kycDocumentUrl")).isNull();
        assertThat(seenByOwner).containsEntry("email", owner.getEmail());
        assertThat(seenByAdmin).containsEntry("email", owner.getEmail());
    }

    @Test
    void theIdentityAnswerForTheCampaignServiceHoldsNoContactDetails() {
        String admin = callers.get("admin");
        withKycDocument(owner);
        assertThat(status(post("/api/v1/auth/verify-user/" + owner.getId() + "?status=VERIFIED", null, admin)))
                .isEqualTo(HttpStatus.OK);

        assertThat(get("/internal/users/" + owner.getId() + "/identity", admin).getBody())
                .containsOnlyKeys("userId", "role", "kycStatus")
                .containsEntry("userId", owner.getId().intValue())
                .containsEntry("role", "BENEFICIARY")
                .containsEntry("kycStatus", "VERIFIED");
        assertThat(get("/internal/users/" + otherBeneficiary.getId() + "/identity", admin).getBody())
                .containsEntry("kycStatus", null);
        assertThat(status(get("/internal/users/99999999/identity", admin))).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aUserCannotLearnWhetherAnotherEmailExistsThroughKyc() {
        String donor = callers.get("donor");

        HttpStatus existing = status(post("/api/v1/auth/update-kyc",
                Map.of("email", owner.getEmail(), "kycUrl", "http://localhost/files/x.pdf"), donor));
        HttpStatus missing = status(post("/api/v1/auth/update-kyc",
                Map.of("email", "no-such-user@example.com", "kycUrl", "http://localhost/files/x.pdf"), donor));

        assertThat(existing).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(missing).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void tokensThatAreExpiredForgedOrFromAnotherIssuerAreRefused() {
        // Signed by a key this service does not hold, so none of them may be accepted.
        assertThat(status(get("/api/v1/admin/beneficiaries", TestTokens.token(1, "ADMIN")))).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status(get("/api/v1/admin/beneficiaries", TestTokens.expiredToken(1, "ADMIN"))))
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(status(get("/api/v1/admin/beneficiaries", "not-a-token"))).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<Map<String, Object>> refused = get("/api/v1/admin/beneficiaries", "not-a-token");
        assertThat(refused.getHeaders().getFirst("WWW-Authenticate")).startsWith("Bearer");
        assertThat(refused.getBody()).containsEntry("title", "Unauthorized").containsEntry("status", 401);
    }

    private interface Call {
        ResponseEntity<?> as(String token);
    }

    private void expect(SoftAssertions rules, String endpoint, Call call, int... expected) {
        int index = 0;
        for (Map.Entry<String, String> caller : callers.entrySet()) {
            rules.assertThat(call.as(caller.getValue()).getStatusCode().value())
                    .as("%s as %s", endpoint, caller.getKey())
                    .isEqualTo(expected[index++]);
        }
    }

    private static HttpStatus status(ResponseEntity<?> response) {
        return HttpStatus.valueOf(response.getStatusCode().value());
    }
}
