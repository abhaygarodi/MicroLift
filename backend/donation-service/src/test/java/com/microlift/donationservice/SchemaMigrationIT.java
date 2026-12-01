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
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The application only starts if Flyway builds the schema from nothing and Hibernate then
 * accepts it ({@code ddl-auto=validate}), so a loaded context is the main assertion here.
 */
class SchemaMigrationIT extends IntegrationTestBase {

    @Autowired
    private DonationRepository donations;

    @Autowired
    private PayoutRepository payouts;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void migrationsBuildTheSchemaFromEmpty() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class);

        assertThat(applied).isGreaterThanOrEqualTo(1);
    }

    @Test
    void aDonationCanBeStoredAndFoundByDonorAndCampaign() {
        long donorId = newId();
        long campaignId = newId();
        Donation saved = donations.save(Donation.builder()
                .amount(250.0).donorId(donorId).campaignId(campaignId).isAnonymous(true)
                .transactionId("test-txn-1").paymentMethod("TEST").status(Donation.Status.SUCCESS).build());

        assertThat(saved.getDonatedAt()).isNotNull();
        assertThat(donations.findByDonorId(donorId)).extracting(Donation::getId).containsExactly(saved.getId());
        assertThat(donations.findByCampaignId(campaignId)).extracting(Donation::getId).containsExactly(saved.getId());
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
    void theDatabaseRejectsAnUnknownPayoutStatus() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO payouts (beneficiary_id, amount, status) VALUES (1, 10, 'STOLEN')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_payouts_status");
    }
}
