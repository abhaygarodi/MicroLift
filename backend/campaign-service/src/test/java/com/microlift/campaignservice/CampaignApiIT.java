package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.support.IntegrationTest;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/** Calls the running campaign service over HTTP, the way the gateway does. */
@IntegrationTest
class CampaignApiIT {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_LIST =
            new ParameterizedTypeReference<>() {
            };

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
    void aCampaignIsCreatedPendingAndListsItsDocuments() {
        Map<String, Object> request = validCampaign("Books for class 10");
        request.put("documentUrls", List.of("http://localhost/files/fee-letter.pdf"));

        ResponseEntity<Map<String, Object>> created = post("/api/campaigns", request);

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
    void anInvalidCampaignIsRejectedFieldByField() {
        Map<String, Object> request = validCampaign("");
        request.put("goalAmount", -100);
        request.put("endDate", LocalDate.now().minusDays(1).toString());

        ResponseEntity<Map<String, Object>> response = post("/api/campaigns", request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> errors = (List<Map<String, String>>) response.getBody().get("errors");
        assertThat(errors).extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("title", "goalAmount", "endDate");
    }

    @Test
    void anUnknownCategoryIsABadRequest() {
        Map<String, Object> request = validCampaign("Bad category");
        request.put("category", "LOTTERY");

        assertThat(post("/api/campaigns", request).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aMissingCampaignIsNotFound() {
        ResponseEntity<Map<String, Object>> response = http.get().uri("/api/campaigns/999999").retrieve().toEntity(JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("detail", "Campaign not found");
    }

    @Test
    void approvalMovesACampaignFromPendingToThePublicList() {
        Object id = post("/api/campaigns", validCampaign("Dialysis for Ramesh")).getBody().get("id");

        assertThat(idsIn("/api/campaigns/pending")).contains(id);
        assertThat(idsIn("/api/campaigns/active")).doesNotContain(id);

        assertThat(post("/api/campaigns/" + id + "/verify?status=PUBLISHED", null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/campaigns/" + id + "/verify?status=ACTIVE", null).getBody())
                .containsEntry("status", "ACTIVE");

        assertThat(idsIn("/api/campaigns/active")).contains(id);
        assertThat(idsIn("/api/campaigns/pending")).doesNotContain(id);
    }

    @Test
    void fundsAddUpAndReachingTheGoalCompletesTheCampaign() {
        Map<String, Object> request = validCampaign("Laptop for Farhan");
        request.put("goalAmount", 1000);
        Object id = post("/api/campaigns", request).getBody().get("id");
        post("/api/campaigns/" + id + "/verify?status=ACTIVE", null);

        assertThat(addFunds(id, "-50")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(addFunds(id, "400")).isEqualTo(HttpStatus.OK);
        assertThat(campaign(id)).containsEntry("raisedAmount", 400.0).containsEntry("status", "ACTIVE");

        assertThat(addFunds(id, "600")).isEqualTo(HttpStatus.OK);
        assertThat(campaign(id)).containsEntry("raisedAmount", 1000.0).containsEntry("status", "COMPLETED");
        assertThat(idsIn("/api/campaigns/completed")).contains(id);
    }

    @Test
    void aCampaignCanBeDeletedOnce() {
        Object id = post("/api/campaigns", validCampaign("To be removed")).getBody().get("id");

        assertThat(delete("/api/campaigns/" + id)).isEqualTo(HttpStatus.OK);
        assertThat(delete("/api/campaigns/" + id)).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void campaignsOfABeneficiaryAreListed() {
        Map<String, Object> request = validCampaign("Mine");
        request.put("beneficiaryId", 4242);
        Object id = post("/api/campaigns", request).getBody().get("id");

        assertThat(idsIn("/api/campaigns/beneficiary/4242")).containsExactly(id);
    }

    @Test
    void removedAndUndocumentedEndpointsAreGone() {
        assertThat(post("/api/campaigns/fix-legacy-images", null).getStatusCode().is4xxClientError()).isTrue();

        ResponseEntity<Map<String, Object>> docs = http.get().uri("/v3/api-docs").retrieve().toEntity(JSON);
        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) docs.getBody().get("paths");
        assertThat(paths).containsKeys("/api/campaigns", "/api/campaigns/active", "/api/campaigns/{id}/verify")
                .doesNotContainKeys("/api/campaigns/all", "/api/campaigns/fix-legacy-images");
    }

    private static Map<String, Object> validCampaign(String title) {
        Map<String, Object> request = new HashMap<>();
        request.put("title", title);
        request.put("description", "Created by an integration test.");
        request.put("category", "EDUCATION");
        request.put("goalAmount", 40000);
        request.put("location", "Pune");
        request.put("endDate", LocalDate.now().plusDays(30).toString());
        request.put("beneficiaryId", 7);
        return request;
    }

    private ResponseEntity<Map<String, Object>> post(String path, Object body) {
        RestClient.RequestBodySpec request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.body(body);
        }
        return request.retrieve().toEntity(JSON);
    }

    private Map<String, Object> campaign(Object id) {
        return http.get().uri("/api/campaigns/" + id).retrieve().toEntity(JSON).getBody();
    }

    private List<Object> idsIn(String path) {
        return http.get().uri(path).retrieve().toEntity(JSON_LIST).getBody().stream()
                .map(campaign -> campaign.get("id")).toList();
    }

    private HttpStatus addFunds(Object id, String amount) {
        return HttpStatus.valueOf(http.put().uri("/api/campaigns/" + id + "/add-funds?amount=" + amount)
                .retrieve().toBodilessEntity().getStatusCode().value());
    }

    private HttpStatus delete(String path) {
        return HttpStatus.valueOf(http.delete().uri(path).retrieve().toBodilessEntity().getStatusCode().value());
    }
}
