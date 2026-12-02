package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import com.microlift.common.security.TestTokens;
import com.microlift.donationservice.support.CampaignServiceStub;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * A donation from order to captured money, over HTTP against real MySQL and RabbitMQ, with
 * the payment provider played by the stand-in (which signs exactly as the real one does).
 */
class DonationFlowIT extends IntegrationTestBase {

    @Test
    void aDonationIsOrderedPaidConfirmedAndAnnouncedOnce() {
        long donorId = newId();
        long campaignId = newId();
        String token = donor(donorId);

        Map<String, Object> order = startDonation(campaignId, 25_050, token).getBody();
        assertThat(order).containsEntry("amountMinor", 25_050).containsEntry("currency", "INR")
                .containsEntry("gateway", "FAKE").containsKeys("donationId", "orderId", "keyId");
        Object donationId = order.get("donationId");
        assertThat(statusOf(donationId)).isEqualTo("PENDING");

        ResponseEntity<Map<String, Object>> confirmed = confirm(pay(order.get("orderId"), token), token);

        assertThat(confirmed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(confirmed.getBody())
                .containsEntry("status", "CAPTURED")
                .containsEntry("amountMinor", 25_050)
                .containsEntry("amount", 250.5)
                .containsEntry("anonymous", false)
                .containsKeys("transactionId", "donatedAt");
        assertThat(publishedFor(donationId, 1)).singleElement().satisfies(event -> {
            assertThat(event.type()).isEqualTo(EventTopics.DONATION_CAPTURED);
            assertThat(event.campaignId()).isEqualTo(campaignId);
            assertThat(event.amountMinor()).isEqualTo(25_050);
            assertThat(event.currency()).isEqualTo("INR");
            assertThat(event.eventId()).isNotBlank();
        });
        assertThat(getList("/api/donations/donor/" + donorId, token).getBody()).hasSize(1);
        assertThat(getList("/api/donations/campaign/" + campaignId, token).getBody()).hasSize(1);
        // The campaign service was asked, with the donor's own token, before any money was taken.
        assertThat(CAMPAIGN_SERVICE.callsFor(campaignId)).singleElement()
                .satisfies(call -> assertThat(call.authorization()).isEqualTo("Bearer " + token));
    }

    @Test
    void anOrderAloneIsNotADonationToTheCampaign() {
        long donorId = newId();
        long campaignId = newId();
        String token = donor(donorId);

        Object donationId = startDonation(campaignId, 5_000, token).getBody().get("donationId");

        assertThat(getList("/api/donations/campaign/" + campaignId, token).getBody()).isEmpty();
        assertThat(getList("/api/donations/donor/" + donorId, token).getBody()).singleElement()
                .satisfies(donation -> assertThat(donation).containsEntry("status", "PENDING"));
        assertThat(outboxRowsFor(donationId)).isZero();
    }

    @Test
    void theAmountMustBeGivenOnceAndWithinTheLimits() {
        long campaignId = newId();
        String token = donor(newId());

        ResponseEntity<Map<String, Object>> tooSmall = startDonation(campaignId, 999, token);
        assertThat(tooSmall.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat((String) tooSmall.getBody().get("detail")).contains("smallest donation is ₹10");
        assertThat(startDonation(campaignId, 50_000_001, token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/donations/orders", Map.of("campaignId", campaignId), token).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/donations/orders", Map.of("campaignId", campaignId, "amountMinor", 5_000, "amount", 50),
                token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/donations/orders", Map.of("campaignId", campaignId, "amountMinor", -5), token)
                .getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Rupees are accepted from the current web app and converted exactly.
        assertThat(post("/api/donations/orders", Map.of("campaignId", campaignId, "amount", 10.1), token).getBody())
                .containsEntry("amountMinor", 1_010);
    }

    @Test
    void aRepeatedRequestWithTheSameKeyReturnsTheSameOrder() {
        long donorId = newId();
        long campaignId = newId();
        String token = donor(donorId);
        Map<String, String> key = Map.of("Idempotency-Key", "retry-" + donorId);
        Map<String, Object> request = Map.of("campaignId", campaignId, "amountMinor", 7_500);

        Map<String, Object> first = post("/api/donations/orders", request, token, key).getBody();
        Map<String, Object> second = post("/api/donations/orders", request, token, key).getBody();

        assertThat(second).isEqualTo(first);
        assertThat(getList("/api/donations/donor/" + donorId, token).getBody()).hasSize(1);
        assertThat(post("/api/donations/orders", Map.of("campaignId", campaignId, "amountMinor", 9_900), token, key)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        // Another donor may use the same key text: keys belong to the donor.
        assertThat(post("/api/donations/orders", request, donor(newId()), key).getBody().get("orderId"))
                .isNotEqualTo(first.get("orderId"));
    }

    @Test
    void noOrderIsCreatedForACampaignThatCannotTakeDonations() {
        long donorId = newId();
        String token = donor(donorId);

        assertThat(startDonation(CampaignServiceStub.CLOSED_CAMPAIGN, 5_000, token).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(startDonation(CampaignServiceStub.MISSING_CAMPAIGN, 5_000, token).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(startDonation(CampaignServiceStub.BROKEN_CAMPAIGN, 5_000, token).getStatusCode())
                .isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(startDonation(CampaignServiceStub.OWN_CAMPAIGN, 5_000,
                TestTokens.token(CampaignServiceStub.OWNER_OF_OWN_CAMPAIGN, "BENEFICIARY")).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertThat(getList("/api/donations/donor/" + donorId, token).getBody()).isEmpty();
    }

    @Test
    void aConfirmationIsCheckedAgainstTheProviderNotTrusted() {
        long donorId = newId();
        String token = donor(donorId);
        Map<String, Object> order = startDonation(newId(), 5_000, token).getBody();
        Object donationId = order.get("donationId");
        Map<String, Object> paid = pay(order.get("orderId"), token);

        // A made-up signature, a payment the provider never saw, someone else's order, an unknown order.
        assertThat(confirm(Map.of("orderId", paid.get("orderId"), "paymentId", paid.get("paymentId"),
                "signature", "0".repeat(64)), token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(confirm(paid, donor(newId())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(confirm(Map.of("orderId", "order_unknown", "paymentId", "pay_x", "signature", "abc"), token)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(donationId)).isEqualTo("PENDING");
        assertThat(outboxRowsFor(donationId)).isZero();

        assertThat(confirm(paid, token).getBody()).containsEntry("status", "CAPTURED");
    }

    @Test
    void confirmingManyTimesAtOnceCapturesAndAnnouncesTheDonationOnce() throws Exception {
        long donorId = newId();
        String token = donor(donorId);
        Map<String, Object> order = startDonation(newId(), 12_300, token).getBody();
        Object donationId = order.get("donationId");
        Map<String, Object> paid = pay(order.get("orderId"), token);
        String notification = paymentNotification("payment.captured", (String) paid.get("paymentId"),
                order.get("orderId"), 12_300, "captured");

        // The browser's confirmation and the provider's notification race each other, twenty times over.
        List<Callable<Integer>> attempts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            int attempt = i;
            attempts.add(() -> confirm(paid, token).getStatusCode().value());
            attempts.add(() -> deliver(notification, "evt_race_" + donationId + "_" + attempt).getStatusCode().value());
        }
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            for (Future<Integer> attempt : pool.invokeAll(attempts)) {
                assertThat(attempt.get()).isEqualTo(200);
            }
        } finally {
            pool.shutdown();
        }

        assertThat(statusOf(donationId)).isEqualTo("CAPTURED");
        assertThat(outboxRowsFor(donationId)).isEqualTo(1);
        pause(Duration.ofSeconds(1));
        assertThat(publishedFor(donationId, 1)).hasSize(1);
    }

    @Test
    void theCurrentWebAppsMockPaymentStepsStillRecordADonation() {
        long donorId = newId();
        long campaignId = newId();
        String token = donor(donorId);

        Map<String, Object> intent = post("/api/donations/create-payment-intent", Map.of("amount", 500), token).getBody();
        ResponseEntity<Map<String, Object>> verified = post("/api/donations/verify", Map.of("amount", 500,
                "campaignId", campaignId, "donorId", donorId, "isAnonymous", true, "paymentId", intent.get("clientSecret")),
                token);

        assertThat(verified.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(verified.getBody()).containsEntry("status", "CAPTURED").containsEntry("amount", 500.0)
                .containsEntry("amountMinor", 50_000).containsEntry("anonymous", true);
        List<DonationEvent> events = publishedFor(verified.getBody().get("id"), 1);
        assertThat(events).singleElement().satisfies(event -> assertThat(event.amountMinor()).isEqualTo(50_000));
    }

    @Test
    void anAnonymousDonorStaysHiddenFromEveryoneButThemselvesAndAdministrators() {
        long donorId = newId();
        long namedDonorId = newId();
        long campaignId = newId();
        String token = donor(donorId);
        Object orderId = post("/api/donations/orders",
                Map.of("campaignId", campaignId, "amountMinor", 10_000, "anonymous", true), token).getBody().get("orderId");
        confirm(pay(orderId, token), token);
        donate(namedDonorId, campaignId, 5_000);
        String path = "/api/donations/campaign/" + campaignId;

        Map<String, Object> seenByBeneficiary = anonymousOne(getList(path, TestTokens.token(newId(), "BENEFICIARY")));
        Map<String, Object> seenByDonor = anonymousOne(getList(path, token));
        Map<String, Object> seenByAdmin = anonymousOne(getList(path, ADMIN));

        assertThat(seenByBeneficiary.get("donorId")).isNull();
        assertThat(seenByBeneficiary.get("transactionId")).isNull();
        assertThat(seenByBeneficiary).containsEntry("amountMinor", 10_000).containsEntry("anonymous", true);
        assertThat(((Number) seenByDonor.get("donorId")).longValue()).isEqualTo(donorId);
        assertThat(((Number) seenByAdmin.get("donorId")).longValue()).isEqualTo(donorId);
        assertThat((String) seenByAdmin.get("transactionId")).startsWith("pay_fake_");
        // A donor who chose to be named is shown, but their payment reference is not.
        assertThat(getList(path, TestTokens.token(newId(), "BENEFICIARY")).getBody())
                .filteredOn(donation -> Boolean.FALSE.equals(donation.get("anonymous")))
                .singleElement()
                .satisfies(donation -> {
                    assertThat(((Number) donation.get("donorId")).longValue()).isEqualTo(namedDonorId);
                    assertThat(donation.get("transactionId")).isNull();
                });
    }

    private static Map<String, Object> anonymousOne(ResponseEntity<List<Map<String, Object>>> donations) {
        return donations.getBody().stream()
                .filter(donation -> Boolean.TRUE.equals(donation.get("anonymous"))).findFirst().orElseThrow();
    }
}
