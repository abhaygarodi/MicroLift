package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.donationservice.support.CampaignServiceStub;
import com.microlift.donationservice.support.IntegrationTestBase;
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

/** Calls the running donation service over HTTP, the way the gateway does. */
class DonationApiIT extends IntegrationTestBase {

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
    void aPaymentCanBeStartedForAPositiveAmountOnly() {
        ResponseEntity<Map<String, Object>> started = post("/api/donations/create-payment-intent", Map.of("amount", 250));
        assertThat(started.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((String) started.getBody().get("clientSecret")).isNotBlank();

        assertThat(post("/api/donations/create-payment-intent", Map.of("amount", 0)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/donations/create-payment-intent", Map.of()).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aVerifiedDonationIsRecordedAndTheCampaignIsToldOnce() {
        ResponseEntity<Map<String, Object>> donation = post("/api/donations/verify", Map.of(
                "amount", 250, "campaignId", 61, "donorId", 71, "isAnonymous", true, "paymentId", "pay_it_1"));

        assertThat(donation.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(donation.getBody())
                .containsEntry("status", "SUCCESS")
                .containsEntry("amount", 250.0)
                .containsEntry("anonymous", true)
                .containsEntry("transactionId", "pay_it_1");
        assertThat(CAMPAIGN_SERVICE.calls())
                .filteredOn(call -> call.contains("/api/campaigns/61/"))
                .containsExactly("PUT /api/campaigns/61/add-funds?amount=250.0");
        assertThat(list("/api/donations/donor/71")).hasSize(1);
        assertThat(list("/api/donations/campaign/61")).hasSize(1);
    }

    @Test
    void anInvalidDonationIsRejectedFieldByField() {
        ResponseEntity<Map<String, Object>> response = post("/api/donations/verify",
                Map.of("amount", -5, "isAnonymous", false));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> errors = (List<Map<String, String>>) response.getBody().get("errors");
        assertThat(errors).extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("amount", "campaignId", "donorId");
    }

    @Test
    void aDonationToAMissingCampaignIsNotFoundAndNotKept() {
        ResponseEntity<Map<String, Object>> response = post("/api/donations/verify", Map.of(
                "amount", 100, "campaignId", CampaignServiceStub.MISSING_CAMPAIGN, "donorId", 72,
                "isAnonymous", false, "paymentId", "pay_it_2"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(list("/api/donations/donor/72")).isEmpty();
    }

    @Test
    void aDonationIsNotKeptWhenTheCampaignServiceFails() {
        ResponseEntity<Map<String, Object>> response = post("/api/donations/verify", Map.of(
                "amount", 100, "campaignId", CampaignServiceStub.BROKEN_CAMPAIGN, "donorId", 73,
                "isAnonymous", false, "paymentId", "pay_it_3"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(list("/api/donations/donor/73")).isEmpty();
    }

    @Test
    void aDonationCannotBeRecordedWithoutThePaymentStep() {
        ResponseEntity<Map<String, Object>> response = post("/api/donations",
                Map.of("amount", 5000, "campaignId", 62, "donorId", 74));

        assertThat(response.getStatusCode().is4xxClientError()).isTrue();
        assertThat(list("/api/donations/donor/74")).isEmpty();
    }

    @Test
    void aPayoutIsRequestedThenApprovedExactlyOnce() {
        ResponseEntity<Map<String, Object>> requested = post("/api/payouts/request?beneficiaryId=81&amount=1500", null);
        assertThat(requested.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(requested.getBody()).containsEntry("status", "PENDING").containsEntry("amount", 1500.0);
        Object id = requested.getBody().get("id");

        ResponseEntity<Map<String, Object>> approved = put("/api/payouts/" + id + "/approve");
        assertThat(approved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(approved.getBody()).containsEntry("status", "PROCESSED").containsKey("transactionReference");

        assertThat(put("/api/payouts/" + id + "/approve").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(list("/api/payouts/beneficiary/81")).singleElement()
                .satisfies(payout -> assertThat(payout).containsEntry("status", "PROCESSED"));
    }

    @Test
    void payoutRequestsAreValidatedAndMissingPayoutsAreNotFound() {
        assertThat(post("/api/payouts/request?beneficiaryId=82&amount=-1", null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/payouts/request?beneficiaryId=82", null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(put("/api/payouts/999999/approve").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void apiDocumentationListsThePublishedEndpointsOnly() {
        ResponseEntity<Map<String, Object>> docs = http.get().uri("/v3/api-docs").retrieve().toEntity(JSON);

        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) docs.getBody().get("paths");
        assertThat(paths).containsKeys("/api/donations/verify", "/api/payouts/request")
                .doesNotContainKey("/api/donations");
    }

    private ResponseEntity<Map<String, Object>> post(String path, Object body) {
        RestClient.RequestBodySpec request = http.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.body(body);
        }
        return request.retrieve().toEntity(JSON);
    }

    private ResponseEntity<Map<String, Object>> put(String path) {
        return http.put().uri(path).retrieve().toEntity(JSON);
    }

    private List<Map<String, Object>> list(String path) {
        return http.get().uri(path).retrieve().toEntity(JSON_LIST).getBody();
    }
}
