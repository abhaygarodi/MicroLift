package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.TestTokens;
import com.microlift.donationservice.support.CampaignServiceStub;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Calls the running donation service over HTTP, the way the gateway does. */
class DonationApiIT extends IntegrationTestBase {

    @Test
    void aPaymentCanBeStartedForAPositiveAmountOnly() {
        String token = donor(newId());

        ResponseEntity<Map<String, Object>> started = post("/api/donations/create-payment-intent", Map.of("amount", 250), token);
        assertThat(started.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat((String) started.getBody().get("clientSecret")).isNotBlank();

        assertThat(post("/api/donations/create-payment-intent", Map.of("amount", 0), token).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/donations/create-payment-intent", Map.of(), token).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void aVerifiedDonationIsRecordedAndTheCampaignIsToldOnceWithTheDonorsToken() {
        long donorId = newId();
        long campaignId = newId();
        String token = donor(donorId);

        ResponseEntity<Map<String, Object>> donation =
                post("/api/donations/verify", donation(donorId, campaignId, 250, true, "pay_it_1"), token);

        assertThat(donation.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(donation.getBody())
                .containsEntry("status", "SUCCESS")
                .containsEntry("amount", 250.0)
                .containsEntry("anonymous", true)
                .containsEntry("transactionId", "pay_it_1");
        assertThat(CAMPAIGN_SERVICE.callsFor(campaignId)).singleElement().satisfies(call -> {
            assertThat(call.request()).isEqualTo("PUT /internal/campaigns/" + campaignId + "/funds?amount=250.0");
            assertThat(call.authorization()).isEqualTo("Bearer " + token);
        });
        assertThat(getList("/api/donations/donor/" + donorId, token).getBody()).hasSize(1);
        assertThat(getList("/api/donations/campaign/" + campaignId, token).getBody()).hasSize(1);
    }

    @Test
    void anAnonymousDonorStaysHiddenFromEveryoneButThemselvesAndAdministrators() {
        long donorId = newId();
        long campaignId = newId();
        post("/api/donations/verify", donation(donorId, campaignId, 100, true, "pay_secret_ref"), donor(donorId));
        long namedDonorId = newId();
        post("/api/donations/verify", donation(namedDonorId, campaignId, 50, false, "pay_named_ref"), donor(namedDonorId));
        String path = "/api/donations/campaign/" + campaignId;

        Map<String, Object> seenByBeneficiary = anonymousOne(getList(path, TestTokens.token(newId(), "BENEFICIARY")));
        Map<String, Object> seenByDonor = anonymousOne(getList(path, donor(donorId)));
        Map<String, Object> seenByAdmin = anonymousOne(getList(path, ADMIN));

        assertThat(seenByBeneficiary.get("donorId")).isNull();
        assertThat(seenByBeneficiary.get("transactionId")).isNull();
        assertThat(seenByBeneficiary).containsEntry("amount", 100.0).containsEntry("anonymous", true);
        assertThat(((Number) seenByDonor.get("donorId")).longValue()).isEqualTo(donorId);
        assertThat(((Number) seenByAdmin.get("donorId")).longValue()).isEqualTo(donorId);
        assertThat(seenByAdmin).containsEntry("transactionId", "pay_secret_ref");

        // A donor who chose to be named is shown, but their payment reference is not.
        assertThat(getList(path, TestTokens.token(newId(), "BENEFICIARY")).getBody())
                .filteredOn(donation -> Boolean.FALSE.equals(donation.get("anonymous")))
                .singleElement()
                .satisfies(donation -> {
                    assertThat(((Number) donation.get("donorId")).longValue()).isEqualTo(namedDonorId);
                    assertThat(donation.get("transactionId")).isNull();
                });
    }

    @Test
    void anInvalidDonationIsRejectedFieldByField() {
        ResponseEntity<Map<String, Object>> response = post("/api/donations/verify",
                Map.of("amount", -5, "isAnonymous", false), donor(newId()));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> errors = (List<Map<String, String>>) response.getBody().get("errors");
        assertThat(errors).extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("amount", "campaignId", "donorId");
    }

    @Test
    void aDonationToAMissingCampaignIsNotFoundAndNotKept() {
        long donorId = newId();

        ResponseEntity<Map<String, Object>> response = post("/api/donations/verify",
                donation(donorId, CampaignServiceStub.MISSING_CAMPAIGN, 100, false, "pay_it_2"), donor(donorId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(getList("/api/donations/donor/" + donorId, donor(donorId)).getBody()).isEmpty();
    }

    @Test
    void aDonationIsNotKeptWhenTheCampaignServiceFails() {
        long donorId = newId();

        ResponseEntity<Map<String, Object>> response = post("/api/donations/verify",
                donation(donorId, CampaignServiceStub.BROKEN_CAMPAIGN, 100, false, "pay_it_3"), donor(donorId));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(getList("/api/donations/donor/" + donorId, donor(donorId)).getBody()).isEmpty();
    }

    @Test
    void aDonationCannotBeRecordedWithoutThePaymentStep() {
        long donorId = newId();

        ResponseEntity<Map<String, Object>> response = post("/api/donations",
                Map.of("amount", 5000, "campaignId", newId(), "donorId", donorId), donor(donorId));

        assertThat(response.getStatusCode().is4xxClientError()).isTrue();
        assertThat(getList("/api/donations/donor/" + donorId, donor(donorId)).getBody()).isEmpty();
    }

    @Test
    void aPayoutIsRequestedThenApprovedExactlyOnce() {
        long beneficiaryId = newId();

        ResponseEntity<Map<String, Object>> requested =
                post("/api/payouts/request?beneficiaryId=" + beneficiaryId + "&amount=1500", null, ADMIN);
        assertThat(requested.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(requested.getBody()).containsEntry("status", "PENDING").containsEntry("amount", 1500.0);
        Object id = requested.getBody().get("id");

        ResponseEntity<Map<String, Object>> approved = put("/api/payouts/" + id + "/approve", ADMIN);
        assertThat(approved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(approved.getBody()).containsEntry("status", "PROCESSED").containsKey("transactionReference");

        assertThat(put("/api/payouts/" + id + "/approve", ADMIN).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(getList("/api/payouts/beneficiary/" + beneficiaryId, TestTokens.token(beneficiaryId, "BENEFICIARY"))
                .getBody()).singleElement()
                .satisfies(payout -> assertThat(payout).containsEntry("status", "PROCESSED"));
    }

    @Test
    void payoutRequestsAreValidatedAndMissingPayoutsAreNotFound() {
        assertThat(post("/api/payouts/request?beneficiaryId=82&amount=-1", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/payouts/request?beneficiaryId=82", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(put("/api/payouts/999999/approve", ADMIN).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void apiDocumentationListsThePublishedEndpointsOnly() {
        ResponseEntity<Map<String, Object>> docs = get("/v3/api-docs", null);

        assertThat(docs.getStatusCode()).isEqualTo(HttpStatus.OK);
        @SuppressWarnings("unchecked")
        Map<String, Object> paths = (Map<String, Object>) docs.getBody().get("paths");
        assertThat(paths).containsKeys("/api/donations/verify", "/api/payouts/request")
                .doesNotContainKey("/api/donations");
    }

    private static Map<String, Object> anonymousOne(ResponseEntity<List<Map<String, Object>>> donations) {
        return donations.getBody().stream()
                .filter(donation -> Boolean.TRUE.equals(donation.get("anonymous"))).findFirst().orElseThrow();
    }
}
