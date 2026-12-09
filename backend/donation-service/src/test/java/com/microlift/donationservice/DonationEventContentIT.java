package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;

import com.microlift.common.events.DonationEvent;
import com.microlift.common.events.EventTopics;
import com.microlift.donationservice.support.CampaignServiceStub;
import com.microlift.donationservice.support.IntegrationTestBase;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What a captured donation tells the other services: enough for the campaign total and for
 * the emails, as identifiers and the campaign's title, and nothing personal.
 */
class DonationEventContentIT extends IntegrationTestBase {

    @Test
    void theEventNamesTheDonorTheBeneficiaryAndTheCampaignByIdAndTitleOnly() {
        long donorId = newId();
        long owner = newId();
        long campaignId = CampaignServiceStub.campaignOwnedBy(owner);

        Map<String, Object> donation = donate(donorId, campaignId, 42_000);

        DonationEvent event = publishedFor(donation.get("id"), 1).get(0);
        assertThat(event.type()).isEqualTo(EventTopics.DONATION_CAPTURED);
        assertThat(event.amountMinor()).isEqualTo(42_000);
        assertThat(event.donorId()).isEqualTo(donorId);
        assertThat(event.beneficiaryId()).isEqualTo(owner);
        assertThat(event.campaignTitle()).isEqualTo("Campaign " + campaignId);
        assertThat(event.anonymous()).isFalse();
        String stored = jdbc.queryForObject("SELECT payload FROM outbox_events WHERE event_id = ?", String.class,
                event.eventId());
        assertThat(stored).doesNotContainIgnoringCase("email").doesNotContainIgnoringCase("name\"")
                .doesNotContain("pay_").doesNotContain("order_");
    }

    @Test
    void anAnonymousDonationSaysSoInItsEvent() {
        String donor = donor(newId());
        Object orderId = post("/api/v1/donations/orders",
                Map.of("campaignId", newId(), "amountMinor", 15_000, "anonymous", true), donor).getBody().get("orderId");

        Map<String, Object> donation = confirm(pay(orderId, donor), donor).getBody();

        assertThat(publishedFor(donation.get("id"), 1).get(0).anonymous()).isTrue();
    }
}
