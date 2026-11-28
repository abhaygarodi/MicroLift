package com.microlift.donationservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.donationservice.entity.Donation;
import com.microlift.donationservice.entity.Payout;
import com.microlift.donationservice.repository.DonationRepository;
import com.microlift.donationservice.repository.PayoutRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Starts the whole service against an empty MySQL 8.4. The context only loads if Flyway
 * builds the schema from nothing and Hibernate then accepts it ({@code ddl-auto=validate}).
 */
@SpringBootTest
@Testcontainers
class SchemaMigrationIT {

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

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
        Donation saved = donations.save(Donation.builder()
                .amount(250.0).donorId(11L).campaignId(22L).isAnonymous(true)
                .transactionId("test-txn-1").paymentMethod("TEST").status(Donation.Status.SUCCESS).build());

        assertThat(saved.getDonatedAt()).isNotNull();
        assertThat(donations.findByDonorId(11L)).extracting(Donation::getId).contains(saved.getId());
        assertThat(donations.findByCampaignId(22L)).extracting(Donation::getId).contains(saved.getId());
    }

    @Test
    void aNewPayoutStartsPending() {
        Payout saved = payouts.save(Payout.builder().beneficiaryId(33L).amount(1000.0).build());

        Payout found = payouts.findById(saved.getId()).orElseThrow();
        assertThat(found.getStatus()).isEqualTo(Payout.Status.PENDING);
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(payouts.findByBeneficiaryId(33L)).hasSize(1);
    }

    @Test
    void theDatabaseRejectsAnUnknownPayoutStatus() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO payouts (beneficiary_id, amount, status) VALUES (1, 10, 'STOLEN')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_payouts_status");
    }
}
