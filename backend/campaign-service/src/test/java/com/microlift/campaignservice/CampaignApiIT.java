package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.support.IntegrationTestBase;
import com.microlift.common.security.TestTokens;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Calls the running campaign service over HTTP, the way the gateway does. */
class CampaignApiIT extends IntegrationTestBase {

    @Test
    void aCampaignIsCreatedPendingAndItsOwnerSeesItsDocuments() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("Books for class 10", owner);
        request.put("documentUrls", List.of("http://localhost/files/fee-letter.pdf"));

        ResponseEntity<Map<String, Object>> created = post("/api/campaigns", request, beneficiary(owner));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody())
                .containsEntry("title", "Books for class 10")
                .containsEntry("status", "PENDING")
                .containsEntry("category", "EDUCATION")
                .containsEntry("raisedAmount", 0.0);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> documents = (List<Map<String, Object>>) created.getBody().get("documents");
        assertThat(documents).singleElement().satisfies(document -> assertThat(document)
                .containsEntry("url", "http://localhost/files/fee-letter.pdf")
                .containsEntry("status", "PENDING"));
    }

    @Test
    void verificationDocumentsAreNeverShownToThePublic() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("Private papers", owner);
        request.put("documentUrls", List.of("http://localhost/files/id-card.pdf"));
        Object id = post("/api/campaigns", request, beneficiary(owner)).getBody().get("id");
        post("/api/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN);

        assertThat(documentsOf(get("/api/campaigns/" + id, null))).isEmpty();
        assertThat(documentsOf(get("/api/campaigns/" + id, TestTokens.token(newUserId(), "DONOR")))).isEmpty();
        assertThat(documentsOf(get("/api/campaigns/" + id, beneficiary(owner)))).hasSize(1);
        assertThat(documentsOf(get("/api/campaigns/" + id, ADMIN))).hasSize(1);
        assertThat(getList("/api/campaigns/active", null).getBody())
                .filteredOn(campaign -> id.equals(campaign.get("id")))
                .singleElement()
                .satisfies(campaign -> assertThat((List<?>) campaign.get("documents")).isEmpty());
    }

    @Test
    void anInvalidCampaignIsRejectedFieldByField() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("", owner);
        request.put("goalAmount", -100);
        request.put("endDate", LocalDate.now().minusDays(1).toString());

        ResponseEntity<Map<String, Object>> response = post("/api/campaigns", request, beneficiary(owner));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> errors = (List<Map<String, String>>) response.getBody().get("errors");
        assertThat(errors).extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("title", "goalAmount", "endDate");
    }

    @Test
    void anUnknownCategoryIsABadRequest() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("Bad category", owner);
        request.put("category", "LOTTERY");

        assertThat(post("/api/campaigns", request, beneficiary(owner)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aMissingCampaignIsNotFound() {
        ResponseEntity<Map<String, Object>> response = get("/api/campaigns/999999", null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("detail", "Campaign not found");
    }

    @Test
    void approvalMovesACampaignFromPendingToThePublicList() {
        Object id = createCampaign("Dialysis for Ramesh", newUserId());

        assertThat(idsIn("/api/campaigns/pending", ADMIN)).contains(id);
        assertThat(idsIn("/api/campaigns/active", null)).doesNotContain(id);
        assertThat(get("/api/campaigns/" + id, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        assertThat(post("/api/campaigns/" + id + "/verify?status=PUBLISHED", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getBody())
                .containsEntry("status", "ACTIVE");

        assertThat(idsIn("/api/campaigns/active", null)).contains(id);
        assertThat(idsIn("/api/campaigns/pending", ADMIN)).doesNotContain(id);
        assertThat(get("/api/campaigns/" + id, null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void fundsAddUpAndReachingTheGoalCompletesTheCampaign() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("Laptop for Farhan", owner);
        request.put("goalAmount", 1000);
        Object id = post("/api/campaigns", request, beneficiary(owner)).getBody().get("id");
        post("/api/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN);
        String donor = TestTokens.token(newUserId(), "DONOR");

        assertThat(addFunds(id, "-50", donor)).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(addFunds(id, "400", donor)).isEqualTo(HttpStatus.OK);
        assertThat(get("/api/campaigns/" + id, null).getBody())
                .containsEntry("raisedAmount", 400.0).containsEntry("status", "ACTIVE");

        assertThat(addFunds(id, "600", donor)).isEqualTo(HttpStatus.OK);
        assertThat(get("/api/campaigns/" + id, null).getBody())
                .containsEntry("raisedAmount", 1000.0).containsEntry("status", "COMPLETED");
        assertThat(idsIn("/api/campaigns/completed", null)).contains(id);
        assertThat(addFunds(999999, "10", donor)).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aCampaignCanBeDeletedOnce() {
        Object id = createCampaign("To be removed", newUserId());

        assertThat(delete("/api/campaigns/" + id, ADMIN).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(delete("/api/campaigns/" + id, ADMIN).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void campaignsOfABeneficiaryAreListedForThem() {
        long owner = newUserId();
        Object id = createCampaign("Mine", owner);

        assertThat(idsIn("/api/campaigns/beneficiary/" + owner, beneficiary(owner))).containsExactly(id);
    }

    @Test
    void theDocumentationListsThePublicApiAndNotTheInternalOne() {
        ResponseEntity<Map<String, Object>> docs = get("/v3/api-docs", null);

        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) docs.getBody().get("paths");
        assertThat(paths).containsKeys("/api/campaigns", "/api/campaigns/active", "/api/campaigns/{id}/verify")
                .doesNotContainKeys("/api/campaigns/all", "/api/campaigns/fix-legacy-images",
                        "/api/campaigns/{id}/add-funds", "/internal/campaigns/{id}/funds");
    }

    private HttpStatus addFunds(Object id, String amount, String token) {
        return HttpStatus.valueOf(put("/internal/campaigns/" + id + "/funds?amount=" + amount, token)
                .getStatusCode().value());
    }

    @SuppressWarnings("unchecked")
    private static List<Object> documentsOf(ResponseEntity<Map<String, Object>> campaign) {
        return (List<Object>) campaign.getBody().get("documents");
    }
}
