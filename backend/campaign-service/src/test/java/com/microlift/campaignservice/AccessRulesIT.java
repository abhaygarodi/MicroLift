package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.support.IntegrationTestBase;
import com.microlift.common.security.TestTokens;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/**
 * Who may call what in the campaign service. Each endpoint is called as nobody, as a donor,
 * as the beneficiary who owns the campaign, as a different beneficiary and as an administrator.
 */
class AccessRulesIT extends IntegrationTestBase {

    private long ownerId;
    private Map<String, String> callers;

    @BeforeEach
    void people() {
        ownerId = newUserId();
        callers = new LinkedHashMap<>();
        callers.put("anonymous", null);
        callers.put("donor", TestTokens.token(newUserId(), "DONOR"));
        callers.put("owner", beneficiary(ownerId));
        callers.put("other", beneficiary(newUserId()));
        callers.put("admin", ADMIN);
    }

    @Test
    void everyEndpointAnswersEachKindOfCallerAsDesigned() {
        Object active = createActiveCampaign("Open campaign", ownerId);
        Map<String, Object> withDocument = validCampaign("Waiting for approval", ownerId);
        withDocument.put("documentUrls", List.of("http://localhost/files/id.pdf"));
        Map<String, Object> pendingCampaign = post("/api/campaigns", withDocument, beneficiary(ownerId)).getBody();
        Object pending = pendingCampaign.get("id");
        @SuppressWarnings("unchecked")
        Object documentId = ((List<Map<String, Object>>) pendingCampaign.get("documents")).get(0).get("id");
        Object disposable = createCampaign("To be deleted", ownerId);
        SoftAssertions rules = new SoftAssertions();

        //                                                                   anonymous donor owner other admin
        expect(rules, "GET  /api/campaigns/active", c -> getList("/api/campaigns/active", c), 200, 200, 200, 200, 200);
        expect(rules, "GET  /api/campaigns/completed", c -> getList("/api/campaigns/completed", c), 200, 200, 200, 200, 200);
        expect(rules, "GET  /api/campaigns/{active}", c -> get("/api/campaigns/" + active, c), 200, 200, 200, 200, 200);
        expect(rules, "GET  /api/campaigns/{pending}", c -> get("/api/campaigns/" + pending, c), 404, 404, 200, 404, 200);
        expect(rules, "GET  /api/campaigns/pending", c -> getList("/api/campaigns/pending", c), 401, 403, 403, 403, 200);
        expect(rules, "POST /api/campaigns (for the owner)",
                c -> post("/api/campaigns", validCampaign("Rule check", ownerId), c), 401, 403, 200, 403, 200);
        expect(rules, "GET  /api/campaigns/beneficiary/{owner}",
                c -> getList("/api/campaigns/beneficiary/" + ownerId, c), 401, 403, 200, 403, 200);
        expect(rules, "POST /api/campaigns/{id}/verify",
                c -> post("/api/campaigns/" + active + "/verify?status=ACTIVE", null, c), 401, 403, 403, 403, 200);
        expect(rules, "POST /api/campaigns/{id}/upload-document",
                c -> uploadDocument(pending, c), 401, 403, 200, 403, 200);
        expect(rules, "GET  /api/campaigns/documents/{id}",
                c -> get("/api/campaigns/documents/" + documentId, c), 401, 403, 200, 403, 200);
        expect(rules, "GET  /internal/campaigns/{id}",
                c -> get("/internal/campaigns/" + active, c), 401, 200, 200, 200, 200);
        // Read by the nightly reconciliation, which has no user and no token. Not routed by the gateway.
        expect(rules, "GET  /internal/campaigns/raised-totals",
                c -> getList("/internal/campaigns/raised-totals?ids=" + active, c), 200, 200, 200, 200, 200);
        // Totals can no longer be changed over HTTP by anyone: they follow donation events.
        expect(rules, "PUT  /internal/campaigns/{id}/funds (removed)",
                c -> put("/internal/campaigns/" + active + "/funds?amount=1", c), 401, 404, 404, 404, 404);
        expect(rules, "PUT  /api/campaigns/{id}/add-funds (removed)",
                c -> put("/api/campaigns/" + active + "/add-funds?amount=1", c), 401, 404, 404, 404, 404);
        expect(rules, "DELETE /api/campaigns/{id}",
                c -> delete("/api/campaigns/" + disposable, c), 401, 403, 403, 403, 200);

        rules.assertAll();
    }

    @Test
    void aBeneficiaryCannotCreateACampaignInSomeoneElsesName() {
        long victim = newUserId();

        ResponseEntity<Map<String, Object>> response =
                post("/api/campaigns", validCampaign("Not mine", victim), callers.get("other"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(idsIn("/api/campaigns/beneficiary/" + victim, ADMIN)).isEmpty();
    }

    @Test
    void tokensThatAreExpiredForgedOrFromAnotherIssuerAreRefusedEvenOnPublicPaths() {
        for (String bad : List.of(TestTokens.expiredToken(1, "ADMIN"), TestTokens.forgedToken(1, "ADMIN"),
                TestTokens.tokenFromAnotherIssuer(1, "ADMIN"), "not-a-token")) {
            assertThat(get("/api/campaigns/pending", bad).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(getList("/api/campaigns/active", bad).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        ResponseEntity<Map<String, Object>> refused = get("/api/campaigns/pending", null);
        assertThat(refused.getHeaders().getFirst("WWW-Authenticate")).startsWith("Bearer");
        assertThat(refused.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(refused.getBody()).containsEntry("title", "Unauthorized").containsEntry("status", 401);
        assertThat(get("/api/campaigns/pending", callers.get("donor")).getBody())
                .containsEntry("title", "Forbidden").containsEntry("status", 403);
    }

    private ResponseEntity<Map<String, Object>> uploadDocument(Object campaignId, String token) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("documentType", "FEE_LETTER");
        form.add("file", new ByteArrayResource(new byte[] {1, 2, 3}) {
            @Override
            public String getFilename() {
                return "letter.pdf";
            }
        });
        return authorized(http.post().uri("/api/campaigns/" + campaignId + "/upload-document")
                .contentType(MediaType.MULTIPART_FORM_DATA).body(form), token).retrieve().toEntity(JSON);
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
}
