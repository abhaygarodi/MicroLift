package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.security.TestTokens;
import com.microlift.donationservice.support.CampaignServiceStub;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Who may call what in the donation service. Each endpoint is called as nobody, as the
 * donor the request is about, as a different donor, as the beneficiary the payouts belong
 * to and as an administrator.
 */
class AccessRulesIT extends IntegrationTestBase {

    private long donorId;
    private long beneficiaryId;
    private Map<String, String> callers;

    @BeforeEach
    void people() {
        donorId = newId();
        beneficiaryId = newId();
        callers = new LinkedHashMap<>();
        callers.put("anonymous", null);
        callers.put("donor", donor(donorId));
        callers.put("other donor", donor(newId()));
        callers.put("beneficiary", TestTokens.token(beneficiaryId, "BENEFICIARY"));
        callers.put("admin", ADMIN);
    }

    @Test
    void everyEndpointAnswersEachKindOfCallerAsDesigned() {
        long campaignId = newId();
        String donorToken = donor(donorId);
        Map<String, Object> paid = pay(startDonation(campaignId, 5_000, donorToken).getBody().get("orderId"), donorToken);
        // The beneficiary's own campaign, with money in it, and payouts requested by another administrator.
        long ownCampaign = CampaignServiceStub.campaignOwnedBy(beneficiaryId);
        donate(donorId, ownCampaign, 500_000);
        String otherAdmin = TestTokens.token(2, "ADMIN");
        Map<String, Long> payout = Map.of("campaignId", ownCampaign, "amountMinor", 1_000L);
        Object toApprove = post("/api/v1/payouts", payout, otherAdmin).getBody().get("id");
        Object toReject = post("/api/v1/payouts", payout, otherAdmin).getBody().get("id");
        String unsigned = paymentNotification("payment.captured", "pay_x", "order_x", 5_000, "captured");
        SoftAssertions rules = new SoftAssertions();

        //                                                              anonymous donor other-donor beneficiary admin
        expect(rules, "POST /api/v1/donations/orders",
                c -> startDonation(campaignId, 5_000, c), 401, 200, 200, 200, 200);
        expect(rules, "POST /api/v1/donations/confirm (the donor's order)",
                c -> confirm(paid, c), 401, 200, 403, 403, 403);
        expect(rules, "GET  /api/v1/donations/donor/{donor}",
                c -> getList("/api/v1/donations/donor/" + donorId, c), 401, 200, 403, 403, 200);
        expect(rules, "GET  /api/v1/donations/campaign/{id}",
                c -> getList("/api/v1/donations/campaign/" + campaignId, c), 401, 200, 200, 200, 200);
        // A notification is judged by its signature alone; a token, even an administrator's, does not help.
        expect(rules, "POST /api/v1/webhooks/razorpay (unsigned)",
                c -> post("/api/v1/webhooks/razorpay", unsigned, c), 401, 401, 401, 401, 401);
        expect(rules, "POST /api/v1/donations (removed)",
                c -> post("/api/v1/donations", Map.of("amount", 5000, "campaignId", campaignId, "donorId", donorId), c),
                401, 404, 404, 404, 404);
        expect(rules, "POST /api/v1/donations/create-payment-intent (removed)",
                c -> post("/api/v1/donations/create-payment-intent", Map.of("amount", 50), c), 401, 404, 404, 404, 404);
        expect(rules, "POST /api/v1/donations/verify (removed)",
                c -> post("/api/v1/donations/verify", Map.of("amount", 50, "campaignId", campaignId, "donorId", donorId),
                        c), 401, 404, 404, 404, 404);
        expect(rules, "POST /api/v1/payouts", c -> post("/api/v1/payouts", payout, c), 401, 403, 403, 403, 201);
        expect(rules, "POST /api/v1/payouts/request (removed)",
                c -> post("/api/v1/payouts/request?campaignId=" + ownCampaign + "&amount=10", null, c),
                401, 404, 404, 404, 404);
        expect(rules, "GET  /api/v1/payouts/campaign/{id}/funds",
                c -> get("/api/v1/payouts/campaign/" + ownCampaign + "/funds", c), 401, 403, 403, 200, 200);
        expect(rules, "GET  /api/v1/payouts/beneficiary/{beneficiary}",
                c -> getList("/api/v1/payouts/beneficiary/" + beneficiaryId, c), 401, 403, 403, 200, 200);
        expect(rules, "GET  /api/v1/payouts", c -> getList("/api/v1/payouts", c), 401, 403, 403, 403, 200);
        expect(rules, "PUT  /api/v1/payouts/{id}/approve",
                c -> put("/api/v1/payouts/" + toApprove + "/approve", c), 401, 403, 403, 403, 200);
        expect(rules, "PUT  /api/v1/payouts/{id}/paid",
                c -> put("/api/v1/payouts/" + toApprove + "/paid", Map.of("bankReference", "UTR-ACCESS-" + toApprove), c),
                401, 403, 403, 403, 200);
        expect(rules, "PUT  /api/v1/payouts/{id}/reject",
                c -> put("/api/v1/payouts/" + toReject + "/reject", Map.of("reason", "Not needed"), c),
                401, 403, 403, 403, 200);

        Object run = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM reconciliation_runs", Long.class);
        expect(rules, "GET  /api/v1/reconciliation/runs",
                c -> getList("/api/v1/reconciliation/runs", c), 401, 403, 403, 403, 200);
        expect(rules, "POST /api/v1/reconciliation/runs",
                c -> post("/api/v1/reconciliation/runs", null, c), 401, 403, 403, 403, 202);
        expect(rules, "GET  /api/v1/reconciliation/runs/{id} (none yet)",
                c -> get("/api/v1/reconciliation/runs/" + run + "000", c), 401, 403, 403, 403, 404);

        rules.assertAll();
    }

    @Test
    void aDonationCannotBeRecordedInSomeoneElsesName() {
        long victim = newId();
        long campaignId = newId();

        // The donor is always the caller; a donor named in the request is not taken.
        post("/api/v1/donations/orders", Map.of("amountMinor", 99_900, "campaignId", campaignId, "donorId", victim),
                callers.get("other donor"));

        assertThat(getList("/api/v1/donations/donor/" + victim, ADMIN).getBody()).isEmpty();
    }

    @Test
    void tokensThatAreExpiredForgedOrFromAnotherIssuerAreRefused() {
        for (String bad : List.of(TestTokens.expiredToken(1, "ADMIN"), TestTokens.forgedToken(1, "ADMIN"),
                TestTokens.tokenFromAnotherIssuer(1, "ADMIN"), "not-a-token")) {
            assertThat(getList("/api/v1/payouts", bad).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(startDonation(newId(), 5_000, bad).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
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
