package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.campaignservice.funds.ContributionService;
import com.microlift.campaignservice.support.IntegrationTestBase;
import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The two rules the administrator screens used to enforce on their own, now kept by the
 * service: a campaign goes live only once its beneficiary's identity is accepted, and a
 * campaign that has received money is never deleted.
 */
class GoLiveAndDeleteRulesIT extends IntegrationTestBase {

    private static final AtomicLong DONATION_IDS = new AtomicLong(900_000);

    @Autowired
    private ContributionService contributions;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aCampaignDoesNotGoLiveBeforeItsBeneficiarysIdentityIsAccepted() {
        for (String identity : new String[] {"PENDING", "REJECTED"}) {
            long owner = newUserId();
            AUTH_SERVICE.identity(owner, identity);
            Object id = createCampaign("Identity " + identity, owner);

            assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                    .as(identity).isEqualTo(HttpStatus.CONFLICT);
            assertThat(status(id)).as(identity).isEqualTo("PENDING");
        }
    }

    @Test
    void theAuthServiceIsAskedWithTheApprovingAdministratorsToken() {
        long owner = newUserId();
        Object id = createCampaign("Asked with the admin token", owner);

        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(status(id)).isEqualTo("ACTIVE");
        assertThat(AUTH_SERVICE.calls()).singleElement().satisfies(call -> {
            assertThat(call.request()).isEqualTo("GET /internal/users/" + owner + "/identity");
            assertThat(call.authorization()).isEqualTo("Bearer " + ADMIN);
        });
    }

    @Test
    void onceTheIdentityIsAcceptedTheSameCampaignCanBeApproved() {
        long owner = newUserId();
        AUTH_SERVICE.identity(owner, "PENDING");
        Object id = createCampaign("Approved on the second try", owner);
        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        AUTH_SERVICE.identity(owner, "VERIFIED");

        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getBody())
                .containsEntry("status", "ACTIVE");
    }

    @Test
    void whenTheAuthServiceCannotAnswerNothingGoesLive() {
        long owner = newUserId();
        Object id = createCampaign("Auth service down", owner);
        AUTH_SERVICE.unavailable(true);

        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(status(id)).isEqualTo("PENDING");
    }

    @Test
    void aCampaignWhoseBeneficiaryHasNoAccountDoesNotGoLive() {
        long owner = newUserId();
        AUTH_SERVICE.noAccount(owner);
        Object id = createCampaign("Account removed", owner);

        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(status(id)).isEqualTo("PENDING");
    }

    @Test
    void takingACampaignDownOrApprovingItAgainDoesNotAskAboutTheIdentity() {
        long owner = newUserId();
        Object live = createActiveCampaign("Already live", owner);
        Object pending = createCampaign("To be refused", owner);
        AUTH_SERVICE.reset();
        // Whatever happened to the identity since, an administrator can always take a campaign down.
        AUTH_SERVICE.identity(owner, "REJECTED");
        AUTH_SERVICE.unavailable(true);

        assertThat(post("/api/v1/campaigns/" + live + "/verify?status=ACTIVE", null, ADMIN).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(post("/api/v1/campaigns/" + live + "/verify?status=REJECTED", null, ADMIN).getBody())
                .containsEntry("status", "REJECTED");
        assertThat(post("/api/v1/campaigns/" + pending + "/verify?status=REJECTED", null, ADMIN).getBody())
                .containsEntry("status", "REJECTED");
        assertThat(AUTH_SERVICE.calls()).isEmpty();
    }

    @Test
    void aCampaignThatHasReceivedMoneyIsNotDeleted() {
        Object id = createActiveCampaign("Has donations", newUserId());
        contributions.apply(new DonationEvent(UUID.randomUUID().toString(), EventTopics.DONATION_CAPTURED,
                Instant.now(), DONATION_IDS.incrementAndGet(), ((Number) id).longValue(), 10_000, "INR"));

        assertThat(delete("/api/v1/campaigns/" + id, ADMIN).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        assertThat(status(id)).isEqualTo("ACTIVE");
        // Taking it down is the way to stop it.
        assertThat(post("/api/v1/campaigns/" + id + "/verify?status=REJECTED", null, ADMIN).getBody())
                .containsEntry("status", "REJECTED")
                .containsEntry("raisedAmountMinor", 10_000);
    }

    @Test
    void aCampaignWithoutMoneyCanStillBeDeleted() {
        Object id = createActiveCampaign("Live, nothing raised", newUserId());

        assertThat(delete("/api/v1/campaigns/" + id, ADMIN).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM campaigns WHERE id = ?", Integer.class, id)).isZero();
    }

    private String status(Object campaignId) {
        return jdbc.queryForObject("SELECT status FROM campaigns WHERE id = ?", String.class, campaignId);
    }
}
