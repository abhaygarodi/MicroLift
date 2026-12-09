package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.support.IntegrationTestBase;
import com.microlift.common.files.MediaFiles;
import com.microlift.common.files.MediaServiceStub;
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
        request.put("goalAmountMinor", 123_456);
        String picture = pictureOf(owner);
        String feeLetter = documentOf(owner);
        // The client names each file by whatever address it knows it under.
        request.put("imageUrl", "http://localhost:8080/api/v1/media/files" + picture.substring(picture.lastIndexOf('/')));
        request.put("documentUrls", List.of(feeLetter));

        ResponseEntity<Map<String, Object>> created = post("/api/v1/campaigns", request, beneficiary(owner));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody())
                .containsEntry("title", "Books for class 10")
                .containsEntry("status", "PENDING")
                .containsEntry("imageUrl", picture)
                .containsEntry("category", "EDUCATION")
                .containsEntry("goalAmountMinor", 123_456)
                .containsEntry("raisedAmountMinor", 0)
                .containsEntry("currency", "INR")
                .doesNotContainKeys("goalAmount", "raisedAmount");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> documents = (List<Map<String, Object>>) created.getBody().get("documents");
        assertThat(documents).singleElement().satisfies(document -> assertThat(document)
                .containsEntry("url", feeLetter)
                .containsEntry("status", "PENDING"));
    }

    @Test
    void aPictureOrDocumentThatIsNotTheBeneficiarysOwnUploadIsRefusedAndNothingIsCreated() {
        long owner = newUserId();
        long someoneElse = newUserId();

        for (String picture : List.of("https://evil.example/tracker.png", "http://localhost/files/pic.png",
                pictureOf(someoneElse), documentOf(owner), MEDIA_SERVICE.missingFile(),
                MEDIA_SERVICE.unfinishedFile(MediaFiles.CAMPAIGN_IMAGE, owner))) {
            Map<String, Object> request = validCampaign("Bad picture", owner);
            request.put("imageUrl", picture);
            assertThat(post("/api/v1/campaigns", request, beneficiary(owner)).getStatusCode()).as(picture)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        for (String document : List.of("http://localhost/files/id.pdf", documentOf(someoneElse), pictureOf(owner),
                MEDIA_SERVICE.file(MediaFiles.KYC_DOCUMENT, owner), MEDIA_SERVICE.missingFile(),
                MEDIA_SERVICE.unfinishedFile(MediaFiles.CAMPAIGN_DOCUMENT, owner))) {
            Map<String, Object> request = validCampaign("Bad document", owner);
            request.put("documentUrls", List.of(documentOf(owner), document));
            assertThat(post("/api/v1/campaigns", request, beneficiary(owner)).getStatusCode()).as(document)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }

        assertThat(idsIn("/api/v1/campaigns/beneficiary/" + owner, ADMIN)).isEmpty();
    }

    @Test
    void aCampaignWithoutAPictureGetsAPlaceholder() {
        long owner = newUserId();

        ResponseEntity<Map<String, Object>> created = post("/api/v1/campaigns", validCampaign("No picture", owner),
                beneficiary(owner));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((String) created.getBody().get("imageUrl")).startsWith("https://picsum.photos/");
        assertThat(MEDIA_SERVICE.calls()).isEmpty();
    }

    @Test
    void aDocumentCanBeAttachedLaterByTheOwnerOrAnAdministrator() {
        long owner = newUserId();
        Object id = createCampaign("More papers", owner);
        String byOwner = documentOf(owner);
        String byAdmin = documentOf(1);
        String ownerToken = beneficiary(owner);

        ResponseEntity<Map<String, Object>> first = post("/api/v1/campaigns/" + id + "/documents",
                Map.of("url", byOwner, "type", "MEDICAL_REPORT"), ownerToken);
        ResponseEntity<Map<String, Object>> second = post("/api/v1/campaigns/" + id + "/documents",
                Map.of("url", byAdmin, "type", "FEE_LETTER"), ADMIN);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(documentsOf(get("/api/v1/campaigns/" + id, ownerToken)))
                .extracting(document -> ((Map<?, ?>) document).get("url") + " " + ((Map<?, ?>) document).get("type"))
                .containsExactly(byOwner + " MEDICAL_REPORT", byAdmin + " FEE_LETTER");
        // The media service was asked with the token of whoever attached the document.
        assertThat(MEDIA_SERVICE.calls()).extracting(MediaServiceStub.Call::authorization)
                .containsExactly("Bearer " + ownerToken, "Bearer " + ADMIN);

        assertThat(post("/api/v1/campaigns/" + id + "/documents", Map.of("url", documentOf(newUserId()), "type", "X"),
                ownerToken).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/campaigns/" + id + "/documents", Map.of("url", byOwner), ownerToken).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(documentsOf(get("/api/v1/campaigns/" + id, ownerToken))).hasSize(2);
    }

    @Test
    void whenTheMediaServiceIsDownNoCampaignIsCreated() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("Media service down", owner);
        request.put("documentUrls", List.of(documentOf(owner)));
        MEDIA_SERVICE.unavailable(true);

        assertThat(post("/api/v1/campaigns", request, beneficiary(owner)).getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(idsIn("/api/v1/campaigns/beneficiary/" + owner, ADMIN)).isEmpty();
    }

    @Test
    void verificationDocumentsAreNeverShownToThePublic() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("Private papers", owner);
        request.put("documentUrls", List.of(documentOf(owner)));
        Object id = post("/api/v1/campaigns", request, beneficiary(owner)).getBody().get("id");
        post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN);

        assertThat(documentsOf(get("/api/v1/campaigns/" + id, null))).isEmpty();
        assertThat(documentsOf(get("/api/v1/campaigns/" + id, TestTokens.token(newUserId(), "DONOR")))).isEmpty();
        assertThat(documentsOf(get("/api/v1/campaigns/" + id, beneficiary(owner)))).hasSize(1);
        assertThat(documentsOf(get("/api/v1/campaigns/" + id, ADMIN))).hasSize(1);
        assertThat(allPages("/api/v1/campaigns/active", null))
                .filteredOn(campaign -> id.equals(campaign.get("id")))
                .singleElement()
                .satisfies(campaign -> assertThat((List<?>) campaign.get("documents")).isEmpty());
    }

    @Test
    void anInvalidCampaignIsRejectedFieldByField() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("", owner);
        request.put("goalAmountMinor", -100);
        request.put("endDate", LocalDate.now().minusDays(1).toString());

        ResponseEntity<Map<String, Object>> response = post("/api/v1/campaigns", request, beneficiary(owner));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> errors = (List<Map<String, String>>) response.getBody().get("errors");
        assertThat(errors).extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("title", "goalAmountMinor", "endDate");
    }

    @Test
    void anUnknownCategoryIsABadRequest() {
        long owner = newUserId();
        Map<String, Object> request = validCampaign("Bad category", owner);
        request.put("category", "LOTTERY");

        assertThat(post("/api/v1/campaigns", request, beneficiary(owner)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aMissingCampaignIsNotFound() {
        ResponseEntity<Map<String, Object>> response = get("/api/v1/campaigns/999999", null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("detail", "Campaign not found");
    }

    @Test
    void approvalMovesACampaignFromPendingToThePublicList() {
        Object id = createCampaign("Dialysis for Ramesh", newUserId());

        assertThat(idsIn("/api/v1/campaigns/pending", ADMIN)).contains(id);
        assertThat(idsOnAllPages("/api/v1/campaigns/active", null)).doesNotContain(id);
        assertThat(get("/api/v1/campaigns/" + id, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=PUBLISHED", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getBody())
                .containsEntry("status", "ACTIVE");

        assertThat(idsOnAllPages("/api/v1/campaigns/active", null)).contains(id);
        assertThat(idsIn("/api/v1/campaigns/pending", ADMIN)).doesNotContain(id);
        assertThat(get("/api/v1/campaigns/" + id, null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void theDonationServiceCanAskWhetherACampaignIsOpen() {
        long owner = newUserId();
        Object pending = createCampaign("Not open yet", owner);
        Object active = createActiveCampaign("Open", owner);
        String donor = TestTokens.token(newUserId(), "DONOR");

        assertThat(get("/internal/campaigns/" + active, donor).getBody())
                .containsEntry("openForDonations", true)
                .containsEntry("status", "ACTIVE")
                .containsEntry("beneficiaryId", (int) owner);
        assertThat(get("/internal/campaigns/" + pending, donor).getBody())
                .containsEntry("openForDonations", false)
                .containsEntry("status", "PENDING");
        assertThat(get("/internal/campaigns/999999", donor).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aCampaignCanBeDeletedOnce() {
        Object id = createCampaign("To be removed", newUserId());

        assertThat(delete("/api/v1/campaigns/" + id, ADMIN).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(delete("/api/v1/campaigns/" + id, ADMIN).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void campaignsOfABeneficiaryAreListedForThem() {
        long owner = newUserId();
        Object id = createCampaign("Mine", owner);

        assertThat(idsIn("/api/v1/campaigns/beneficiary/" + owner, beneficiary(owner))).containsExactly(id);
    }

    @Test
    void theDocumentationListsThePublicApiAndNotTheInternalOne() {
        ResponseEntity<Map<String, Object>> docs = get("/v3/api-docs", null);

        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) docs.getBody().get("paths");
        assertThat(paths).containsKeys("/api/v1/campaigns", "/api/v1/campaigns/active", "/api/v1/campaigns/{id}/verify")
                .doesNotContainKeys("/api/v1/campaigns/all", "/api/v1/campaigns/fix-legacy-images",
                        "/api/v1/campaigns/{id}/add-funds", "/internal/campaigns/{id}", "/internal/campaigns/{id}/funds");
    }

    @SuppressWarnings("unchecked")
    private static List<Object> documentsOf(ResponseEntity<Map<String, Object>> campaign) {
        return (List<Object>) campaign.getBody().get("documents");
    }
}
