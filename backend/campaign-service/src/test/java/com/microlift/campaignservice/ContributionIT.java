package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.config.MessagingConfig;
import com.microlift.campaignservice.funds.ContributionService;
import com.microlift.campaignservice.support.IntegrationTestBase;
import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * The raised total of a campaign follows donation events, against a real MySQL and a real
 * RabbitMQ: counted once, exact under load, and no message is ever lost.
 */
class ContributionIT extends IntegrationTestBase {

    private static final AtomicLong DONATION_IDS = new AtomicLong(500_000);

    @Autowired
    private RabbitTemplate rabbit;

    @Autowired
    private ContributionService contributions;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aCapturedDonationReachesTheCampaignThroughTheBrokerAndIsCountedOnce() {
        Object campaignId = createActiveCampaign("Through the broker", newUserId());
        DonationEvent first = captured(campaignId, 25_000);
        DonationEvent second = captured(campaignId, 5_050);

        publish(first);
        publish(first);
        publish(second);
        publish(first);

        await(() -> raised(campaignId) == 30_050);
        assertThat(get("/api/campaigns/" + campaignId, null).getBody())
                .containsEntry("raisedAmountMinor", 30_050)
                .containsEntry("raisedAmount", 300.5)
                .containsEntry("currency", "INR");
        assertThat(contributionsFor(campaignId)).isEqualTo(2);
    }

    @Test
    void aThousandDonationsArrivingTogetherAddUpExactly() throws Exception {
        Object campaignId = createActiveCampaign("Under load", newUserId());
        jdbc.update("UPDATE campaigns SET goal_amount_minor = 900000000 WHERE id = ?", campaignId);
        List<DonationEvent> events = new ArrayList<>();
        long expected = 0;
        for (int i = 0; i < 1_000; i++) {
            long amount = 1_000 + (i % 97) * 13L;
            events.add(captured(campaignId, amount));
            expected += amount;
        }
        // Every event is delivered twice, as a broker may do, from 32 threads at once.
        List<Callable<Boolean>> deliveries = new ArrayList<>();
        for (DonationEvent event : events) {
            deliveries.add(() -> contributions.apply(event));
            deliveries.add(() -> contributions.apply(event));
        }

        ExecutorService pool = Executors.newFixedThreadPool(32);
        long changed = 0;
        try {
            for (Future<Boolean> delivery : pool.invokeAll(deliveries)) {
                changed += delivery.get() ? 1 : 0;
            }
        } finally {
            pool.shutdown();
        }

        assertThat(changed).isEqualTo(1_000);
        assertThat(raised(campaignId)).isEqualTo(expected);
        assertThat(contributionsFor(campaignId)).isEqualTo(1_000);
        assertThat(jdbc.queryForObject("SELECT SUM(amount_minor) FROM campaign_contributions WHERE campaign_id = ?",
                Long.class, campaignId)).isEqualTo(expected);
    }

    @Test
    void reachingTheGoalCompletesTheCampaignAndARefundReopensIt() {
        Object campaignId = createActiveCampaign("To the goal and back", newUserId());
        jdbc.update("UPDATE campaigns SET goal_amount_minor = 100000 WHERE id = ?", campaignId);
        DonationEvent big = captured(campaignId, 60_000);
        DonationEvent last = captured(campaignId, 40_000);

        contributions.apply(big);
        assertThat(status(campaignId)).isEqualTo("ACTIVE");
        contributions.apply(last);
        assertThat(status(campaignId)).isEqualTo("COMPLETED");
        assertThat(idsIn("/api/campaigns/completed", null)).contains(campaignId);

        DonationEvent refund = new DonationEvent(UUID.randomUUID().toString(), EventTopics.DONATION_REFUNDED, Instant.now(),
                last.donationId(), last.campaignId(), 40_000, "INR");
        assertThat(contributions.apply(refund)).isTrue();
        assertThat(contributions.apply(refund)).isFalse();

        assertThat(raised(campaignId)).isEqualTo(60_000);
        assertThat(status(campaignId)).isEqualTo("ACTIVE");
    }

    @Test
    void theTotalsReadByTheNightlyReconciliationShowWhatWasRaisedAndWhatWasApplied() {
        Object funded = createActiveCampaign("Compared every night", newUserId());
        Object untouched = createActiveCampaign("Nothing given yet", newUserId());
        DonationEvent kept = captured(funded, 12_000);
        DonationEvent returned = captured(funded, 8_000);
        contributions.apply(kept);
        contributions.apply(returned);
        contributions.apply(new DonationEvent(UUID.randomUUID().toString(), EventTopics.DONATION_REFUNDED, Instant.now(),
                returned.donationId(), returned.campaignId(), 8_000, "INR"));

        List<Map<String, Object>> totals = getList(
                "/internal/campaigns/raised-totals?ids=" + funded + "," + untouched + ",987654321", null).getBody();

        // A campaign nobody knows is left out, so the caller can tell "zero" from "missing".
        assertThat(totals).hasSize(2);
        assertThat(totals.get(0)).containsEntry("raisedMinor", 12_000).containsEntry("appliedMinor", 12_000);
        assertThat(totals.get(1)).containsEntry("raisedMinor", 0).containsEntry("appliedMinor", 0);
        // The total drifting away from the events applied to it would show as two different numbers.
        jdbc.update("UPDATE campaigns SET raised_amount_minor = 11000 WHERE id = ?", funded);
        assertThat(getList("/internal/campaigns/raised-totals?ids=" + funded, null).getBody().get(0))
                .containsEntry("raisedMinor", 11_000).containsEntry("appliedMinor", 12_000);
    }

    @Test
    void totalsAreReadForAtMostTwoHundredCampaignsAtATime() {
        String ids = LongStream.rangeClosed(1, 201).mapToObj(String::valueOf)
                .collect(Collectors.joining(","));

        assertThat(getList("/internal/campaigns/raised-totals?ids=" + ids, null).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void anApprovalIsNotLostWhenDonationsArriveAtTheSameMoment() {
        Object campaignId = createActiveCampaign("Edited while funded", newUserId());

        contributions.apply(captured(campaignId, 7_700));
        // The administrator's save must not put the total back to what it read earlier.
        assertThat(post("/api/campaigns/" + campaignId + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(raised(campaignId)).isEqualTo(7_700);
    }

    @Test
    void aMessageThatCannotBeAppliedGoesToTheDeadLetterQueueAndDoesNotBlockTheNext() {
        Object campaignId = createActiveCampaign("After a bad message", newUserId());

        rabbit.convertAndSend(EventTopics.EXCHANGE, EventTopics.DONATION_CAPTURED, "this is not a donation event");
        publish(captured(campaignId, 1_500));

        await(() -> raised(campaignId) == 1_500);
        Message deadLetter = rabbit.receive(MessagingConfig.DONATION_EVENTS_DEAD_LETTERS, 15_000);
        assertThat(deadLetter).isNotNull();
        assertThat(new String(deadLetter.getBody())).isEqualTo("this is not a donation event");
    }

    @Test
    void aDonationForADeletedCampaignIsAcceptedAndChangesNothingElse() {
        Object campaignId = createActiveCampaign("Still here", newUserId());

        assertThat(contributions.apply(captured(99_999_999L, 2_000))).isTrue();

        assertThat(raised(campaignId)).isZero();
    }

    private DonationEvent captured(Object campaignId, long amountMinor) {
        return new DonationEvent(UUID.randomUUID().toString(), EventTopics.DONATION_CAPTURED, Instant.now(),
                DONATION_IDS.incrementAndGet(), ((Number) campaignId).longValue(), amountMinor, "INR");
    }

    private void publish(DonationEvent event) {
        rabbit.convertAndSend(EventTopics.EXCHANGE, event.type(), json.writeValueAsString(event));
    }

    private long raised(Object campaignId) {
        return jdbc.queryForObject("SELECT raised_amount_minor FROM campaigns WHERE id = ?", Long.class, campaignId);
    }

    private String status(Object campaignId) {
        return jdbc.queryForObject("SELECT status FROM campaigns WHERE id = ?", String.class, campaignId);
    }

    private int contributionsFor(Object campaignId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM campaign_contributions WHERE campaign_id = ?", Integer.class,
                campaignId);
    }

    private static void await(Supplier<Boolean> condition) {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(20));
        while (Instant.now().isBefore(deadline)) {
            if (condition.get()) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("The expected state was not reached within 20 seconds");
    }
}
