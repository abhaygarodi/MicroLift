package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.EventTopics;
import com.microlift.common.events.PayoutEvent;
import com.microlift.common.security.TestTokens;
import com.microlift.donationservice.support.CampaignServiceStub;
import com.microlift.donationservice.support.ContainersConfig;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Paying a campaign's money out: never more than the campaign has, never on one
 * administrator's word alone, and "paid" only with the bank's reference.
 */
class PayoutIT extends IntegrationTestBase {

    private static final long REQUESTER_ID = 11;
    private static final long APPROVER_ID = 12;
    private static final String REQUESTER = TestTokens.token(REQUESTER_ID, "ADMIN");
    private static final String APPROVER = TestTokens.token(APPROVER_ID, "ADMIN");

    @Test
    void aPayoutGoesFromRequestThroughASecondAdministratorToPaid() {
        long campaignId = campaignWith(100_000);

        ResponseEntity<Map<String, Object>> requested = request(campaignId, 60_000, REQUESTER);

        assertThat(requested.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(requested.getBody()).containsEntry("status", "PENDING").containsEntry("amountMinor", 60_000)
                .containsEntry("currency", "INR").doesNotContainKey("amount")
                .containsEntry("campaignId", (int) campaignId)
                .containsEntry("beneficiaryId", (int) CampaignServiceStub.SOMEONE_ELSE)
                .containsEntry("requestedBy", (int) REQUESTER_ID);
        Object id = requested.getBody().get("id");
        // Requested money is set aside at once.
        assertThat(funds(campaignId)).containsEntry("receivedMinor", 100_000).containsEntry("reservedMinor", 60_000)
                .containsEntry("paidOutMinor", 0).containsEntry("availableMinor", 40_000);

        ResponseEntity<Map<String, Object>> approved = put("/api/v1/payouts/" + id + "/approve", APPROVER);

        assertThat(approved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(approved.getBody()).containsEntry("status", "APPROVED").containsEntry("approvedBy", (int) APPROVER_ID);
        assertThat(approved.getBody().get("approvedAt")).isNotNull();
        assertThat(approved.getBody().get("transactionReference")).isNull();

        String reference = "UTR" + newId();
        ResponseEntity<Map<String, Object>> paid = put("/api/v1/payouts/" + id + "/paid", Map.of("bankReference", reference),
                REQUESTER);

        assertThat(paid.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(paid.getBody()).containsEntry("status", "PROCESSED").containsEntry("transactionReference", reference);
        assertThat(paid.getBody().get("processedAt")).isNotNull();
        assertThat(funds(campaignId)).containsEntry("paidOutMinor", 60_000).containsEntry("reservedMinor", 0)
                .containsEntry("availableMinor", 40_000);
        assertThat(jdbc.queryForObject("SELECT paid_by FROM payouts WHERE id = ?", Long.class, id)).isEqualTo(REQUESTER_ID);
    }

    @Test
    void theAdministratorWhoRequestedAPayoutCannotApproveIt() {
        long campaignId = campaignWith(50_000);
        Object id = request(campaignId, 20_000, REQUESTER).getBody().get("id");

        ResponseEntity<Map<String, Object>> ownApproval = put("/api/v1/payouts/" + id + "/approve", REQUESTER);

        assertThat(ownApproval.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) ownApproval.getBody().get("detail")).contains("different administrator");
        assertThat(payoutStatus(id)).isEqualTo("PENDING");
        // Nothing can be paid on one person's word: not approved means not payable.
        assertThat(put("/api/v1/payouts/" + id + "/paid", Map.of("bankReference", "UTR" + newId()), REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(put("/api/v1/payouts/" + id + "/approve", APPROVER).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void aPayoutLargerThanWhatTheCampaignHasIsRefused() {
        long campaignId = campaignWith(100_000);

        ResponseEntity<Map<String, Object>> tooMuch = request(campaignId, 100_001, REQUESTER);
        assertThat(tooMuch.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) tooMuch.getBody().get("detail")).contains("Only ₹1000 ");

        Object first = request(campaignId, 60_000, REQUESTER).getBody().get("id");
        // A waiting payout already holds its money, whoever asks for the rest.
        ResponseEntity<Map<String, Object>> overTheRest = request(campaignId, 50_000, APPROVER);
        assertThat(overTheRest.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) overTheRest.getBody().get("detail")).contains("Only ₹400 ");

        // Rejecting the first one frees its amount.
        ResponseEntity<Map<String, Object>> rejected = put("/api/v1/payouts/" + first + "/reject",
                Map.of("reason", "Wrong amount"), APPROVER);
        assertThat(rejected.getBody()).containsEntry("status", "REJECTED").containsEntry("rejectionReason", "Wrong amount");
        assertThat(request(campaignId, 50_000, APPROVER).getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // A campaign that received nothing can pay out nothing.
        ResponseEntity<Map<String, Object>> fromNothing = request(newId(), 1_000, REQUESTER);
        assertThat(fromNothing.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) fromNothing.getBody().get("detail")).contains("Only ₹0 ");
    }

    @Test
    void whatThePaymentProviderKeptIsNotAvailableForAPayout() {
        long campaignId = newId();
        String donor = donor(newId());
        Object orderId = startDonation(campaignId, 100_000, donor).getBody().get("orderId");
        Map<String, Object> checkout = pay(orderId, donor);
        // The provider's notification states its fee (236 paise, of which 36 tax).
        String notification = paymentNotification("payment.captured", (String) checkout.get("paymentId"), orderId, 100_000,
                "captured");
        assertThat(deliver(notification, "evt_" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(funds(campaignId)).containsEntry("receivedMinor", 100_000).containsEntry("feesMinor", 236)
                .containsEntry("availableMinor", 99_764);
        assertThat(request(campaignId, 99_765, REQUESTER).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(request(campaignId, 99_764, REQUESTER).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(funds(campaignId)).containsEntry("availableMinor", 0);
    }

    @Test
    void aRefundAfterTheRequestBlocksTheApproval() {
        long campaignId = campaignWith(50_000);
        Map<String, Object> second = donate(newId(), campaignId, 50_000);
        Object id = request(campaignId, 80_000, REQUESTER).getBody().get("id");

        // The second donor gets their money back before anyone approved the payout.
        String refund = refundNotification((String) second.get("transactionId"), 50_000);
        assertThat(deliver(refund, "evt_" + UUID.randomUUID()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(statusOf(second.get("id"))).isEqualTo("REFUNDED");

        ResponseEntity<Map<String, Object>> approval = put("/api/v1/payouts/" + id + "/approve", APPROVER);

        assertThat(approval.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) approval.getBody().get("detail")).contains("no longer has enough money");
        assertThat(payoutStatus(id)).isEqualTo("PENDING");
        assertThat(funds(campaignId)).containsEntry("receivedMinor", 50_000).containsEntry("availableMinor", -30_000);

        put("/api/v1/payouts/" + id + "/reject", Map.of("reason", "A donation was refunded"), APPROVER);
        Object smaller = request(campaignId, 50_000, REQUESTER).getBody().get("id");
        assertThat(put("/api/v1/payouts/" + smaller + "/approve", APPROVER).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void manyRequestsAtOnceNeverSetAsideMoreThanTheCampaignHas() throws Exception {
        long campaignId = campaignWith(100_000);
        int attempts = 30;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                String admin = TestTokens.token(100 + i, "ADMIN");
                calls.add(() -> request(campaignId, 10_000, admin).getStatusCode().value());
            }
            List<Integer> answers = new ArrayList<>();
            for (Future<Integer> answer : pool.invokeAll(calls)) {
                answers.add(answer.get());
            }

            // Exactly ten payouts of 100 rupees fit into 1,000 rupees; every other request is refused cleanly.
            assertThat(answers).filteredOn(status -> status == 201).hasSize(10);
            assertThat(answers).filteredOn(status -> status == 409).hasSize(attempts - 10);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT SUM(amount_minor) FROM payouts WHERE campaign_id = ?", Long.class, campaignId))
                .isEqualTo(100_000);
        assertThat(funds(campaignId)).containsEntry("reservedMinor", 100_000).containsEntry("availableMinor", 0);
    }

    @Test
    void aPayoutNeedsAnApprovedExistingCampaignAndASensibleAmount() {
        assertThat(request(CampaignServiceStub.UNAPPROVED_CAMPAIGN, 1_000, REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(request(CampaignServiceStub.MISSING_CAMPAIGN, 1_000, REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(request(CampaignServiceStub.BROKEN_CAMPAIGN, 1_000, REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.BAD_GATEWAY);
        long campaignId = campaignWith(10_000);
        assertThat(request(campaignId, 0, REQUESTER).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(request(campaignId, -5_000, REQUESTER).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(post("/api/v1/payouts", Map.of("campaignId", campaignId), REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payouts WHERE campaign_id = ?", Integer.class, campaignId))
                .isZero();
    }

    @Test
    void aPayoutIsPaidOnlyOnceApprovedAndABankReferenceIsUsedOnce() {
        long campaignId = campaignWith(100_000);
        Object first = request(campaignId, 30_000, REQUESTER).getBody().get("id");
        Object second = request(campaignId, 30_000, REQUESTER).getBody().get("id");
        String reference = "UTR-" + newId();

        assertThat(put("/api/v1/payouts/" + first + "/paid", Map.of("bankReference", reference), APPROVER).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        put("/api/v1/payouts/" + first + "/approve", APPROVER);
        put("/api/v1/payouts/" + second + "/approve", APPROVER);
        assertThat(put("/api/v1/payouts/" + first + "/approve", APPROVER).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(put("/api/v1/payouts/" + first + "/paid", Map.of("bankReference", " "), APPROVER).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(put("/api/v1/payouts/" + first + "/paid", Map.of("bankReference", "<script>"), APPROVER).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(put("/api/v1/payouts/" + first + "/paid", Map.of("bankReference", reference), APPROVER).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        // Paid is final, and the same transfer cannot settle a second payout.
        assertThat(put("/api/v1/payouts/" + first + "/paid", Map.of("bankReference", "UTR-" + newId()), APPROVER)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(put("/api/v1/payouts/" + first + "/reject", Map.of("reason", "Changed my mind"), APPROVER).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        ResponseEntity<Map<String, Object>> reused = put("/api/v1/payouts/" + second + "/paid",
                Map.of("bankReference", reference), APPROVER);
        assertThat(reused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat((String) reused.getBody().get("detail")).contains("already recorded");
        assertThat(payoutStatus(second)).isEqualTo("APPROVED");

        // An approved payout can still be withdrawn before the transfer.
        assertThat(put("/api/v1/payouts/" + second + "/reject", Map.of("reason", "Account closed"), REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(funds(campaignId)).containsEntry("paidOutMinor", 30_000).containsEntry("reservedMinor", 0)
                .containsEntry("availableMinor", 70_000);

        for (String action : List.of("approve", "paid", "reject")) {
            assertThat(put("/api/v1/payouts/987654321/" + action, Map.of("bankReference", "UTR-X", "reason", "x"), APPROVER)
                    .getStatusCode()).as(action + " of an unknown payout").isEqualTo(HttpStatus.NOT_FOUND);
        }
    }

    @Test
    void theBeneficiarySeesTheirMoneyAndPayoutsButNotWhichAdministratorHandledThem() {
        long owner = newId();
        long campaignId = CampaignServiceStub.campaignOwnedBy(owner);
        donate(newId(), campaignId, 40_000);
        Object id = request(campaignId, 15_000, REQUESTER).getBody().get("id");
        put("/api/v1/payouts/" + id + "/approve", APPROVER);
        String ownerToken = TestTokens.token(owner, "BENEFICIARY");

        assertThat(get("/api/v1/payouts/campaign/" + campaignId + "/funds", ownerToken).getBody())
                .containsEntry("receivedMinor", 40_000).containsEntry("reservedMinor", 15_000)
                .containsEntry("availableMinor", 25_000);
        assertThat(get("/api/v1/payouts/campaign/" + campaignId + "/funds", TestTokens.token(newId(), "BENEFICIARY"))
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        List<Map<String, Object>> seenByOwner = getList("/api/v1/payouts/beneficiary/" + owner, ownerToken).getBody();
        assertThat(seenByOwner).singleElement().satisfies(payout -> {
            assertThat(payout).containsEntry("status", "APPROVED").containsEntry("amountMinor", 15_000)
                    .containsEntry("campaignId", (int) campaignId);
            assertThat(payout.get("requestedBy")).isNull();
            assertThat(payout.get("approvedBy")).isNull();
        });
        List<Map<String, Object>> seenByAdmin = getList("/api/v1/payouts/beneficiary/" + owner, APPROVER).getBody();
        assertThat(seenByAdmin).singleElement().satisfies(payout -> assertThat(payout)
                .containsEntry("requestedBy", (int) REQUESTER_ID).containsEntry("approvedBy", (int) APPROVER_ID));
    }

    @Test
    void aPayoutFromBeforeCampaignsWereRequiredCannotBeApproved() {
        jdbc.update("INSERT INTO payouts (beneficiary_id, amount_minor, status, created_at) VALUES (?, 5000, 'PENDING', NOW(6))",
                newId());
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM payouts WHERE campaign_id IS NULL", Long.class);

        ResponseEntity<Map<String, Object>> approval = put("/api/v1/payouts/" + id + "/approve", APPROVER);

        assertThat(approval.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(payoutStatus(id)).isEqualTo("PENDING");
        // It can be cleared away.
        assertThat(put("/api/v1/payouts/" + id + "/reject", Map.of("reason", "Old test data"), APPROVER).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void aPaidPayoutIsAnnouncedSoTheBeneficiaryCanBeTold() {
        long campaignId = campaignWith(80_000);
        Object id = request(campaignId, 50_000, REQUESTER).getBody().get("id");
        assertThat(put("/api/v1/payouts/" + id + "/approve", APPROVER).getStatusCode()).isEqualTo(HttpStatus.OK);
        String reference = "UTR" + newId();

        assertThat(put("/api/v1/payouts/" + id + "/paid", Map.of("bankReference", reference), REQUESTER).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        PayoutEvent event = json.readValue(jdbc.queryForObject(
                "SELECT payload FROM outbox_events WHERE routing_key = ? AND payload LIKE ?", String.class,
                EventTopics.PAYOUT_PAID, "%\"payoutId\":" + id + ",%"), PayoutEvent.class);
        assertThat(event.type()).isEqualTo(EventTopics.PAYOUT_PAID);
        assertThat(event).extracting(PayoutEvent::payoutId, PayoutEvent::campaignId, PayoutEvent::amountMinor,
                PayoutEvent::currency, PayoutEvent::beneficiaryId, PayoutEvent::bankReference)
                .containsExactly(((Number) id).longValue(), campaignId, 50_000L, "INR", CampaignServiceStub.SOMEONE_ELSE,
                        reference);
        // The title is the one the campaign's donations kept.
        assertThat(event.campaignTitle()).isEqualTo("Campaign " + campaignId);
        // The outbox publisher sends it like any other event, and it arrives as it was written.
        assertThat(receivePayoutEvent(event.eventId())).isEqualTo(event);
        await(() -> jdbc.queryForObject("SELECT published_at IS NOT NULL FROM outbox_events WHERE event_id = ?",
                Boolean.class, event.eventId()), Duration.ofSeconds(20));
    }

    /** Reads the payout events queue until the event with this ID arrives. */
    private PayoutEvent receivePayoutEvent(String eventId) {
        Instant deadline = Instant.now().plusSeconds(20);
        while (Instant.now().isBefore(deadline)) {
            Message message = rabbit.receive(ContainersConfig.PAYOUT_OBSERVER_QUEUE, 1_000);
            PayoutEvent received = message == null ? null : json.readValue(message.getBody(), PayoutEvent.class);
            if (received != null && eventId.equals(received.eventId())) {
                return received;
            }
        }
        throw new AssertionError("Payout event " + eventId + " was not published");
    }

    @Test
    void onlyAPaidPayoutIsAnnounced() {
        long campaignId = campaignWith(80_000);
        Object rejected = request(campaignId, 10_000, REQUESTER).getBody().get("id");
        Object approved = request(campaignId, 20_000, REQUESTER).getBody().get("id");
        put("/api/v1/payouts/" + approved + "/approve", APPROVER);
        put("/api/v1/payouts/" + rejected + "/reject", Map.of("reason", "Wrong amount"), APPROVER);

        for (Object id : List.of(rejected, approved)) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE payload LIKE ?", Integer.class,
                    "%\"payoutId\":" + id + ",%")).as("events for payout " + id).isZero();
        }
    }

    /** A new campaign that has received one donation of the given amount. */
    private long campaignWith(long amountMinor) {
        long campaignId = newId();
        assertThat(donate(newId(), campaignId, amountMinor)).containsEntry("status", "CAPTURED");
        return campaignId;
    }

    private ResponseEntity<Map<String, Object>> request(long campaignId, long amountMinor, String token) {
        return post("/api/v1/payouts", Map.of("campaignId", campaignId, "amountMinor", amountMinor), token);
    }

    private Map<String, Object> funds(long campaignId) {
        return get("/api/v1/payouts/campaign/" + campaignId + "/funds", APPROVER).getBody();
    }

    private String payoutStatus(Object payoutId) {
        return jdbc.queryForObject("SELECT status FROM payouts WHERE id = ?", String.class, payoutId);
    }
}
