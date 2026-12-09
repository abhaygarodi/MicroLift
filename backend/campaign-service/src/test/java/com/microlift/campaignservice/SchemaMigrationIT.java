package com.microlift.campaignservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.campaignservice.entity.Campaign;
import com.microlift.campaignservice.entity.Document;
import com.microlift.campaignservice.repository.CampaignRepository;
import com.microlift.campaignservice.support.IntegrationTestBase;
import java.time.LocalDate;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * The application only starts if Flyway builds the schema from nothing and Hibernate then
 * accepts it ({@code ddl-auto=validate}), so a loaded context is the main assertion here.
 */
class SchemaMigrationIT extends IntegrationTestBase {

    @Autowired
    private CampaignRepository campaigns;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Test
    void everyMigrationAppliesToAnEmptyDatabase() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class);

        assertThat(applied).isGreaterThanOrEqualTo(2);
    }

    @Test
    void aNewCampaignStartsPendingWithNothingRaised() {
        Campaign saved = campaigns.save(campaign("School fees"));

        Campaign found = campaigns.findById(saved.getId()).orElseThrow();
        assertThat(found.getStatus()).isEqualTo(Campaign.Status.PENDING);
        assertThat(found.getGoalAmountMinor()).isEqualTo(4_000_000L);
        assertThat(found.getRaisedAmountMinor()).isZero();
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(campaigns.findByStatus(Campaign.Status.PENDING)).extracting(Campaign::getId).contains(saved.getId());
    }

    @Test
    void savingACampaignNeverOverwritesItsRaisedTotal() {
        Campaign saved = campaigns.save(campaign("Total is not ours to set"));
        jdbc.update("UPDATE campaigns SET raised_amount_minor = 12345, version = version + 1 WHERE id = ?", saved.getId());

        Campaign reloaded = campaigns.findById(saved.getId()).orElseThrow();
        reloaded.setTitle("Edited by an administrator");
        reloaded.setRaisedAmountMinor(0);
        campaigns.saveAndFlush(reloaded);

        assertThat(jdbc.queryForObject("SELECT raised_amount_minor FROM campaigns WHERE id = ?", Long.class,
                saved.getId())).isEqualTo(12_345L);
    }

    @Test
    void documentsAreStoredWithTheirCampaign() {
        Campaign campaign = campaign("Hospital bill");
        campaign.getDocuments().add(Document.builder()
                .url("http://localhost/files/report.pdf").type("MEDICAL_REPORT")
                .status(Document.Status.PENDING).campaign(campaign).build());

        Campaign saved = campaigns.save(campaign);

        Campaign found = campaigns.findById(saved.getId()).orElseThrow();
        assertThat(found.getDocuments()).hasSize(1);
        assertThat(found.getDocuments().get(0).getType()).isEqualTo("MEDICAL_REPORT");
    }

    @Test
    void mediaAddressesFromBeforeTheVersionedApiPointAtIt() {
        String picture = "3b9d6f1a-2c4e-4f8a-b7d5-9e1c0a2f4b6d.png";
        String report = "7e2a4c6b-8d1f-4a3e-9c5b-1f0d2e4a6c8b";
        Campaign withOldAddresses = campaign("Old addresses");
        withOldAddresses.setImageUrl("http://localhost:8080/api/media/files/" + picture);
        withOldAddresses.getDocuments().add(Document.builder()
                .url("http://localhost:8080/api/media/documents/" + report).type("MEDICAL_REPORT")
                .status(Document.Status.PENDING).campaign(withOldAddresses).build());
        Campaign withCurrent = campaign("Current address");
        withCurrent.setImageUrl("http://localhost:8080/api/v1/media/files/" + picture);
        Campaign elsewhere = campaign("Picture stored elsewhere");
        elsewhere.setImageUrl("https://images.example/" + picture);
        long old = campaigns.save(withOldAddresses).getId();
        long current = campaigns.save(withCurrent).getId();
        long other = campaigns.save(elsewhere).getId();

        runMigration("db/migration/V3__api_v1_media_addresses.sql");
        runMigration("db/migration/V3__api_v1_media_addresses.sql");

        assertThat(imageOf(old)).isEqualTo("http://localhost:8080/api/v1/media/files/" + picture);
        assertThat(jdbc.queryForObject("SELECT url FROM documents WHERE campaign_id = ?", String.class, old))
                .isEqualTo("http://localhost:8080/api/v1/media/documents/" + report);
        assertThat(imageOf(current)).isEqualTo("http://localhost:8080/api/v1/media/files/" + picture);
        assertThat(imageOf(other)).isEqualTo("https://images.example/" + picture);
    }

    @Test
    void theDatabaseRejectsAnUnknownStatusAndImpossibleAmounts() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO campaigns (title, status) VALUES ('Bad', 'ARCHIVED')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_campaigns_status");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO campaigns (title, status, goal_amount_minor, raised_amount_minor) VALUES ('Bad', 'ACTIVE', 0, -5)"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_campaigns_amounts");
    }

    private String imageOf(long campaignId) {
        return jdbc.queryForObject("SELECT image_url FROM campaigns WHERE id = ?", String.class, campaignId);
    }

    /** Runs a migration's SQL again, as Flyway would on a database that still had old rows. */
    private void runMigration(String script) {
        new ResourceDatabasePopulator(new ClassPathResource(script)).execute(dataSource);
    }

    private static Campaign campaign(String title) {
        return Campaign.builder()
                .title(title).description("Test campaign").category(Campaign.Category.EDUCATION)
                .goalAmountMinor(4_000_000L).location("Pune").endDate(LocalDate.now().plusDays(30))
                .beneficiaryId(newUserId()).build();
    }
}
