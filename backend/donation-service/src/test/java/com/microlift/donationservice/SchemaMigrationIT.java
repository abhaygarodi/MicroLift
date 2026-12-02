package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.entity.Payout;
import com.microlift.donationservice.repository.DonationRepository;
import com.microlift.donationservice.repository.PayoutRepository;
import com.microlift.donationservice.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * The application only starts if Flyway builds the schema from nothing and Hibernate then
 * accepts it ({@code ddl-auto=validate}), so a loaded context is the main assertion here.
 */
class SchemaMigrationIT extends IntegrationTestBase {

    @Autowired
    private DonationRepository donations;

    @Autowired
    private PayoutRepository payouts;

    @Test
    void everyMigrationAppliesToAnEmptyDatabase() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class);

        assertThat(applied).isGreaterThanOrEqualTo(2);
    }

    @Test
    void aDonationIsStoredInPaiseAndFoundByDonorAndCampaign() {
        long donorId = newId();
        long campaignId = newId();
        Donation saved = donations.save(donation(donorId, campaignId, 25_050, "order_schema_1", "pay_schema_1"));

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(donations.findByDonorIdOrderByCreatedAtDesc(donorId)).extracting(Donation::getAmountMinor)
                .containsExactly(25_050L);
        assertThat(donations.findByCampaignIdAndStatusOrderByCapturedAtDesc(campaignId, Donation.Status.CAPTURED))
                .extracting(Donation::getId).containsExactly(saved.getId());
        assertThat(donations.sumByCampaignAndStatus(campaignId, Donation.Status.CAPTURED)).isEqualTo(25_050L);
    }

    @Test
    void theSameGatewayPaymentCannotBeStoredTwice() {
        donations.saveAndFlush(donation(newId(), newId(), 1_000, "order_schema_2", "pay_schema_2"));

        assertThatThrownBy(() -> donations.saveAndFlush(donation(newId(), newId(), 1_000, "order_schema_3", "pay_schema_2")))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> donations.saveAndFlush(donation(newId(), newId(), 1_000, "order_schema_2", "pay_schema_4")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aNewPayoutStartsPending() {
        long beneficiaryId = newId();
        Payout saved = payouts.save(Payout.builder().beneficiaryId(beneficiaryId).amount(1000.0).build());

        Payout found = payouts.findById(saved.getId()).orElseThrow();
        assertThat(found.getStatus()).isEqualTo(Payout.Status.PENDING);
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(payouts.findByBeneficiaryId(beneficiaryId)).hasSize(1);
    }

    @Test
    void theDatabaseRejectsUnknownStatesAndAmountsThatAreNotPositive() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO payouts (beneficiary_id, amount, status) VALUES (1, 10, 'STOLEN')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_payouts_status");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO donations (amount_minor, donor_id, campaign_id, is_anonymous,"
                + " status, created_at) VALUES (1000, 1, 1, 0, 'SUCCESS', NOW(6))"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_donations_status");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO donations (amount_minor, donor_id, campaign_id, is_anonymous,"
                + " status, created_at) VALUES (0, 1, 1, 0, 'PENDING', NOW(6))"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_donations_amount");
    }

    private static Donation donation(long donorId, long campaignId, long amountMinor, String orderId, String paymentId) {
        return Donation.builder()
                .amountMinor(amountMinor).currency("INR").donorId(donorId).campaignId(campaignId)
                .status(Donation.Status.CAPTURED).gateway("TEST").gatewayOrderId(orderId).gatewayPaymentId(paymentId)
                .capturedAt(java.time.Instant.now()).build();
    }
}
